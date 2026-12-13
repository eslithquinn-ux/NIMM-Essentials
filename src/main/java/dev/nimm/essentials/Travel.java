package dev.nimm.essentials;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

import static dev.nimm.essentials.Requests.Request;

final class Travel {
    static final class Rejected extends RuntimeException {
        final Object[] args;
        Rejected(String key,Object... args) {
            super(key,null,false,false);
            this.args = args;
        }
    }

    static void require(boolean ok,String key) { if (!ok) throw new Rejected(key); }

    private static final class Job {
        final UUID id;
        final String cmd, name;
        final Request request;
        final LocationData start, fixed;
        final long readyAt;
        LocationData candidate;
        Landing ticket;
        int attempts, shown = -1;

        Job(ServerPlayer mover,String cmd,String name,Request request,LocationData fixed,long readyAt) {
            this.id = mover.getUUID();
            this.cmd = cmd;
            this.name = name;
            this.request = request;
            this.start = LocationData.capture(mover);
            this.fixed = fixed;
            this.readyAt = readyAt;
        }
        boolean random() { return cmd.equals("rtp"); }
    }

    final MinecraftServer server;
    final Storage store;
    final Settings cfg;
    final Hooks hooks;
    final Requests requests = new Requests();
    private final Map<UUID,Job> jobs = new LinkedHashMap<>();
    private final Map<UUID,UUID> participants = new HashMap<>();
    private final Map<UUID,Long> throttle = new HashMap<>();
    private int loading;
    private long tick;

    Travel(MinecraftServer server,Storage store,Settings cfg,Hooks hooks) {
        this.server = server;
        this.store = store;
        this.cfg = cfg;
        this.hooks = hooks;
    }

    Storage.Data profile(UUID id) {
        var data = store.player(id);
        require(data != null,"loading");
        return data;
    }

    Storage.Data world() {
        var data = store.world();
        require(data != null,"loading");
        return data;
    }

    boolean rateLimit(UUID id) {
        if (tick < throttle.getOrDefault(id,0L)) return false;
        throttle.put(id,tick+4);
        return true;
    }

    private ServerPlayer online(UUID id) {
        ServerPlayer p = server.getPlayerList().getPlayer(id);
        require(p != null && !p.hasDisconnected(),"offline");
        return p;
    }

    void tell(UUID id,String key,Object... args) {
        var p = server.getPlayerList().getPlayer(id);
        if (p != null) p.sendSystemMessage(cfg.text(key,args));
    }

    private void both(Request r,String key) {
        tell(r.from(),key);
        tell(r.to(),key);
    }

    private void participant(ServerPlayer p) {
        require(p.isAlive() && !p.isRemoved() && !p.isSleeping() && !p.isPassenger()
            && !p.isVehicle() && !p.isSpectator() && !p.isChangingDimension() && !p.hasDisconnected(),"state");
        require(!hooks.occupied(p),"battle");
    }

    static void cooldown(long until,long now) {
        if (until > now) throw new Rejected("cooldown",1+(until-now-1)/1000);
    }

    private boolean bypass(ServerPlayer p,String type) {
        return hooks.allowed(p,"bypass."+type,false);
    }

    static boolean route(Settings s,String from,String to) {
        return !s.denyOutgoing.contains(from) && !s.denyIncoming.contains(to)
            && (s.crossDimension || from.equals(to));
    }

    private void destination(ServerPlayer p, String dim, LocationData pos,boolean peer) {
        String from = p.level().dimension().location().toString();
        require(route(cfg,from,dim),"blocked");
        var level = Landing.level(server,dim);
        if (hooks.managed(dim,cfg)) {
            require(peer && cfg.allowWithinSession && pos != null && hooks.live(p,dim,Landing.block(pos)),"blocked");
        }
        if (pos != null) Landing.checkColumn(hooks,p,level,pos);
    }

    void canSave(ServerPlayer p) {
        participant(p);
        var loc = LocationData.capture(p);
        require(!hooks.managed(loc.dimension(),cfg) && !cfg.denyIncoming.contains(loc.dimension()),"blocked");
        Landing.checkColumn(hooks,p,p.serverLevel(),loc);
        require(Landing.safe(p,p.serverLevel(),loc),"unsafe");
    }

    private void eligible(ServerPlayer mover,boolean random) {
        participant(mover);
        var data = profile(mover.getUUID());
        if (!bypass(mover,"cooldown"))
            cooldown(Math.max(data.travelUntil,random ? data.randomUntil : 0),System.currentTimeMillis());
    }

    private void pair(Request r,boolean accepted) {
        var from = online(r.from());
        var to = online(r.to());
        require(!profile(r.to()).muted,"offline");
        require(hooks.command(from,r.command()) && (!accepted || hooks.command(to,"tpaccept")),"permission");
        var mover = r.here() ? to : from;
        var target = r.here() ? from : to;
        eligible(mover,false);
        participant(target);
        var loc = LocationData.capture(target);
        destination(mover,loc.dimension(),loc,true);
        if (hooks.managed(loc.dimension(),cfg)) require(hooks.live(target,loc.dimension(),Landing.block(loc)),"blocked");
    }

    void request(ServerPlayer sender,ServerPlayer recipient,boolean here) {
        require(sender != recipient,"self");
        var id = sender.getUUID();
        var to = recipient.getUUID();
        require(!participants.containsKey(id) && !participants.containsKey(to),"busy");
        var data = profile(id);
        long now = System.currentTimeMillis();
        boolean skip = bypass(sender,"request");
        if (!skip) cooldown(data.requestUntil,now);
        var r = new Request(id,to,here,now+cfg.requestExpiry*1000L);
        pair(r,false);
        require(requests.offer(r,cfg.maxIncomingRequests),"pending");
        if (!skip) {
            data.requestUntil = now+cfg.requestCooldown*1000L;
            data.dirty = true;
        }
        String name = sender.getGameProfile().getName();
        recipient.sendSystemMessage(cfg.text(r.command(),name,cfg.requestExpiry)
            .append(cfg.button("accept","tpaccept "+name)).append(cfg.button("deny","tpdeny "+name)));
        tell(id,"sent",recipient.getGameProfile().getName());
    }

    void reply(ServerPlayer receiver,UUID sender,boolean accept) {
        Request r = requests.select(receiver.getUUID(),sender,System.currentTimeMillis());
        require(r != null,"none");
        if (accept) {
            require(!participants.containsKey(r.from()) && !participants.containsKey(r.to()),"busy");
            pair(r,true);
            var mover = online(r.mover());
            queue(mover,r.command(),null,r,LocationData.capture(online(r.target())));
        }
        requests.remove(r.from());
        both(r,accept ? "accepted" : "closed");
    }

    void cancelRequest(UUID sender) {
        var r = requests.remove(sender);
        require(r != null,"none");
        both(r,"closed");
    }

    void toggle(UUID id) {
        var data = profile(id);
        data.muted = !data.muted;
        data.dirty = true;
        if (data.muted) {
            for (var r : requests.incoming(id)) both(requests.remove(r.from()),"closed");
            var job = jobs.get(participants.get(id));
            if (job != null && job.request != null && job.request.to().equals(id)) stop(job,"cancelled");
        }
        tell(id,data.muted ? "muted" : "enabled");
    }

    private LocationData resolve(ServerPlayer p,String cmd,String name) {
        var data = profile(p.getUUID());
        LocationData value = switch (cmd) {
            case "home" -> data.places.get(name);
            case "warp" -> {
                require(hooks.warp(p,name,cfg),"permission");
                yield world().places.get(name);
            }
            case "back" -> data.last;
            case "spawn" -> {
                var spawn = world().last;
                if (spawn != null) yield spawn;
                var level = server.overworld();
                BlockPos pos = level.getLevelData().getSpawnPos();
                yield new LocationData("minecraft:overworld",pos.getX()+.5,pos.getY(),pos.getZ()+.5,
                    level.getSharedSpawnAngle(),0);
            }
            default -> throw new Rejected("missing");
        };
        require(value != null && value.valid(),"missing");
        return value;
    }

    void start(ServerPlayer p,String cmd,String name) {
        require(!participants.containsKey(p.getUUID()),"busy");
        boolean random = cmd.equals("rtp");
        eligible(p,random);
        require(hooks.command(p,cmd),"permission");
        LocationData fixed = random ? null : resolve(p,cmd,name);
        destination(p,random ? cfg.rtpDimension : fixed.dimension(),fixed,false);
        queue(p,cmd,name,null,fixed);
    }

    private void queue(ServerPlayer mover,String cmd,String name,Request r,LocationData fixed) {
        long delay = bypass(mover,"warmup") ? 0 : cfg.warmup*20L;
        var job = new Job(mover,cmd,name,r,fixed,tick+delay);
        jobs.put(job.id,job);
        participants.put(job.id,job.id);
        if (r != null) participants.put(r.target(),job.id);
    }

    private void recheck(Job job,ServerPlayer p) {
        if (job.request != null) {
            pair(job.request,true);
            require(!job.fixed.moved(LocationData.capture(online(job.request.target()))),"moved");
        } else {
            eligible(p,job.random());
            require(hooks.command(p,job.cmd),"permission");
            if (!job.random()) require(job.fixed.equals(resolve(p,job.cmd,job.name)),"missing");
            destination(p,job.random() ? cfg.rtpDimension : job.fixed.dimension(),job.fixed,false);
        }
    }

    private void transfer(Job job,ServerPlayer p,ServerLevel level,LocationData pos) {
        LocationData origin = LocationData.capture(p);
        var data = profile(job.id);
        boolean record = !hooks.managed(origin.dimension(),cfg) && !cfg.denyIncoming.contains(origin.dimension());
        boolean skip = bypass(p,"cooldown");
        Runnable cleanup = hooks.departure(p,pos.dimension());
        p.teleportTo(level,pos.x(),pos.y(),pos.z(),pos.yaw(),pos.pitch());
        require(p.level() == level && !p.isRemoved() && p.distanceToSqr(pos.x(),pos.y(),pos.z()) < .0001,"cancelled");
        p.resetFallDistance();
        p.setDeltaMovement(Vec3.ZERO);
        p.hurtMarked = true;
        if (record && origin.valid()) data.last = origin;
        else if (job.cmd.equals("back")) data.last = null;
        long now = System.currentTimeMillis();
        if (!skip) {
            data.travelUntil = now+cfg.cooldown*1000L;
            if (job.random()) data.randomUntil = now+cfg.rtpCooldown*1000L;
        }
        data.dirty = true;
        cleanup.run();
        stop(job,"done");
    }

    private void release(Job job) {
        if (job.ticket == null) return;
        job.ticket.release();
        job.ticket = null;
        loading--;
    }

    private void stop(Job job,String reason,Object... args) {
        if (jobs.remove(job.id) == null) return;
        participants.remove(job.id);
        if (job.request != null) {
            participants.remove(job.request.target());
            tell(job.request.target(),reason,args);
        }
        release(job);
        tell(job.id,reason,args);
    }

    void interrupt(UUID id,String reason) {
        var job = jobs.get(participants.get(id));
        if (job != null) stop(job,reason);
    }

    void disconnect(UUID id) {
        interrupt(id,"cancelled");
        requests.leave(id,r -> tell(r.from().equals(id) ? r.to() : r.from(),"closed"));
        throttle.remove(id);
    }

    void died(ServerPlayer p) {
        UUID id = p.getUUID();
        interrupt(id,"cancelled");
        requests.leave(id,r -> both(r,"closed"));
        var data = store.player(id);
        var loc = LocationData.capture(p);
        if (cfg.deathBack && data != null && loc.valid() && !hooks.managed(loc.dimension(),cfg)
            && !cfg.denyIncoming.contains(loc.dimension())) {
            data.last = loc;
            data.dirty = true;
        }
    }

    void close() {
        for (var job : List.copyOf(jobs.values())) stop(job,"cancelled");
        requests.clear();
        throttle.clear();
    }

    void tick(long tick) {
        this.tick = tick;
        if (tick%10 == 0) requests.expire(System.currentTimeMillis(),r -> both(r,"expired"));
        int starts = 0;
        for (var job : List.copyOf(jobs.values())) {
            try {
                var p = online(job.id);
                LocationData here = LocationData.capture(p);
                require(job.start.dimension().equals(here.dimension()),"cancelled");
                if (cfg.cancelOnMove) require(!job.start.moved(here),"moved");
                require(p.isAlive() && tick < job.readyAt+1200,"cancelled");
                int sec = (int)Math.max(0,(job.readyAt-tick+19)/20);
                if (sec != job.shown) {
                    p.displayClientMessage(cfg.text(sec == 0 ? "search" : "countdown",sec),true);
                    job.shown = sec;
                }
                if (sec > 0) continue;
                if (job.ticket == null) {
                    if (loading >= cfg.maxChunkLoads || starts >= 1) continue;
                    starts++;
                    recheck(job,p);
                    job.candidate = job.random() ? Landing.random(cfg,ThreadLocalRandom.current()) : job.fixed;
                    job.attempts++;
                    var pos = job.candidate;
                    var level = Landing.level(server,pos.dimension());
                    if (job.random()) require(Landing.inRadius(cfg,pos),"unsafe");
                    Landing.checkColumn(hooks,p,level,pos);
                    job.ticket = new Landing(level,pos,job.id,tick);
                    loading++;
                }
                var level = Landing.level(server,job.candidate.dimension());
                require(tick < job.ticket.deadline,"unsafe");
                if (!job.ticket.ready(level)) continue;
                recheck(job,p);
                var pos = job.random() ? job.ticket.surface(job.candidate) : job.candidate;
                Landing.checkColumn(hooks,p,level,pos);
                // Vanilla spawn may be a column hint instead of a standable Y coordinate.
                if (job.cmd.equals("spawn") && world().last == null && !Landing.safe(p,level,pos))
                    pos = job.ticket.surface(pos);
                require(Landing.safe(p,level,pos),"unsafe");
                transfer(job,p,level,pos);
            } catch (Rejected denied) {
                if (job.random() && job.attempts > 0 && job.attempts < cfg.rtpAttempts &&
                    Set.of("claim","unsafe").contains(denied.getMessage())) {
                    release(job);
                    jobs.remove(job.id);
                    jobs.put(job.id,job); // rotate retries behind waiting players
                } else stop(job,denied.getMessage(),denied.args);
            } catch (RuntimeException | LinkageError error) {
                stop(job,"disabled");
                throw error;
            }
        }
    }
}
