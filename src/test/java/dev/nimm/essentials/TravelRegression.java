package dev.nimm.essentials;

import java.nio.file.*;
import java.util.*;

public final class TravelRegression {
    private static int checks;
    private static final LocationData BASE = new LocationData("minecraft:overworld",2.5,70,3.5,90,0);
    private static void check(boolean value,String why) {
        if (!value) throw new AssertionError(why);
        checks++;
    }

    private interface Step { void run() throws Exception; }
    private static void rejects(Step step,String why) {
        try { step.run(); }
        catch (Exception expected) { checks++; return; }
        throw new AssertionError(why);
    }

    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory(Path.of("."),"travel-tests-");
        config(dir);
        requests();
        storage(dir);
        churn(dir);
        new Hooks(Set.of());
        if (args.length > 0) {
            new Hooks(Hooks.MODS);
            System.out.println("Optional API signatures resolved for "+Hooks.MODS);
        }
        System.out.println("Travel regression passed ("+checks+" assertions)");
    }

    static void config(Path dir) throws Exception {
        Path file = dir.resolve("settings.json");
        var cfg = Settings.load(file);
        check(cfg.homes == 5 && cfg.warmup == 3 && cfg.cooldown == 30 && cfg.requestCooldown == 10
            && cfg.requestExpiry == 60 && cfg.rtpCooldown == 60 && !cfg.deathBack
            && cfg.cancelOnDamage && cfg.cancelOnMove && cfg.crossDimension,"defaults");
        check(cfg.rtpMin == 500 && cfg.rtpMax == 5000 && cfg.rtpDimension.equals(BASE.dimension()),"annulus");
        Files.writeString(file, """
            {"messages":{"version":"Nimm Essentials 0.1.0-alpha"}}
            """);
        check(Settings.load(file).messages.get("version").equals("Nimm Essentials {0}"),"update old default version");
        Files.writeString(file, """
            {"messages":{"version":"Custom build {0}"}}
            """);
        check(Settings.load(file).messages.get("version").equals("Custom build {0}"),"retain custom version message");
        String dungeon = "cobblesafari:dungeon_paris";
        cfg.denyIncoming = Set.of(dungeon);
        check(Travel.route(cfg,dungeon,BASE.dimension()),"exits independent");
        check(!Travel.route(cfg,BASE.dimension(),dungeon),"entry denied");
        cfg.denyIncoming = Set.of();
        cfg.denyOutgoing = Set.of(dungeon);
        check(!Travel.route(cfg,dungeon,BASE.dimension()) && Travel.route(cfg,BASE.dimension(),dungeon),"reverse policy");
        cfg.crossDimension = false;
        check(!Travel.route(cfg,BASE.dimension(),dungeon),"cross dimension");
        check(Travel.route(cfg,BASE.dimension(),BASE.dimension()),"local travel");
        var rng = new Random(231);
        int valid = 0;
        for (int i=0;i<10000;i++) {
            var pos = Landing.random(cfg,rng);
            if (Landing.inRadius(cfg,pos)) valid++;
        }
        check(valid > 9900 && !Landing.inRadius(cfg,BASE),"bounded sampling");
        cfg.rtpMax = Integer.MAX_VALUE;
        rejects(cfg::validate,"unsafe radius");
        for (String invalid : List.of("{","{\"homes\":-1}","{\"deathBack\":\"true\"}","{\"denyIncoming\":[\"???\"]}",
                "{\"requiredMods\":[\"typo\"]}","{\"maxChunkLoads\":0}","{\"rtpAttempts\":0}")) {
            Files.writeString(file,invalid);
            rejects(() -> Settings.load(file),"bad config accepted");
        }
        check(TravelCommands.normalize("BaSE-1").equals("base-1"),"case folding");
        for (String invalid : List.of("../home","fake /op","@a","x".repeat(33),""))
            rejects(() -> TravelCommands.normalize(invalid),"unsafe command argument");
        check(!BASE.moved(new LocationData(BASE.dimension(),2.5,70,3.5,0,40)),"rotation");
        check(BASE.moved(new LocationData(BASE.dimension(),2.6,70,3.5,90,0)),"motion");
        check(!new LocationData("BAD",0,1,1,0,0).valid(),"dimension");
        check(!new LocationData(BASE.dimension(),Double.NaN,1,1,0,0).valid(),"NaN");
        check(Hooks.decide("UNDEFINED",true) && !Hooks.decide("UNDEFINED",false),"fallback");
        check(Hooks.decide("TRUE",false) && !Hooks.decide("FALSE",true),"explicit nodes");
        Travel.cooldown(100,100);
        rejects(() -> Travel.cooldown(101,100),"early cooldown");
    }

    static void requests() {
        var box = new Requests();
        UUID a = UUID.randomUUID(), b = UUID.randomUUID(), c = UUID.randomUUID();
        var go = new Requests.Request(a,b,false,100);
        var here = new Requests.Request(c,b,true,150);
        check(go.mover().equals(a) && here.mover().equals(b) && here.target().equals(c),"direction");
        check(!box.offer(new Requests.Request(a,a,false,1),2),"self request");
        check(box.offer(go,2) && !box.offer(go,2),"one outbound");
        check(box.select(b,null,90) == go && box.select(c,a,90) == null,"recipient binding");
        check(!box.offer(here,1) && box.offer(here,2),"inbox limit");
        rejects(() -> box.select(b,null,95),"ambiguous accept");
        check(box.select(b,c,96) == here,"named accept");
        check(box.select(b,a,100) == null,"exact expiry");
        var closed = new ArrayList<Requests.Request>();
        box.expire(100,closed::add);
        check(closed.equals(List.of(go)) && box.select(b,null,101) == here,"expire one");
        box.offer(new Requests.Request(b,a,false,200),2);
        box.leave(b,closed::add);
        check(closed.size() == 3 && box.incoming(b).isEmpty() && box.remove(c) == null,"both indexes removed");
        for (int i=0;i<100;i++) box.offer(new Requests.Request(UUID.randomUUID(),b,false,300),5);
        check(box.incoming(b).size()==5,"saturated inbox");
        box.clear();
        check(box.incoming(b).isEmpty(),"reload");
    }

    static void churn(Path dir) throws Exception {
        var ids = java.util.stream.Stream.generate(UUID::randomUUID).limit(64).toList();
        try (Storage server = new Storage(dir)) {
            ids.forEach(server::join);
            for (int tick=0; tick<1000 && ids.stream().anyMatch(id -> server.player(id)==null); tick++) {
                server.tick(tick);
                Thread.sleep(5);
            }
            check(ids.stream().allMatch(id -> server.player(id)!=null),"64 profiles loaded");
            for (int pass=1;pass<=5;pass++) {
                for (int i=0;i<ids.size();i++) {
                    UUID id=ids.get(i);
                    var user=server.player(id);
                    user.places.put("home",BASE);
                    user.randomUntil=pass*100L+i;
                    user.dirty=true;
                    if (pass==3) { server.leave(id); server.join(id); }
                }
                server.tick(1000+pass);
            }
            ids.forEach(server::leave);
        }
        for (int i=0;i<ids.size();i++) {
            var id=ids.get(i).toString();
            var data=Storage.load(dir.resolve(id+".json"),id);
            check(data.randomUntil==500+i && data.places.get("home").equals(BASE),"ordered flush "+i);
        }
    }

    static void storage(Path dir) throws Exception {
        UUID id = UUID.randomUUID();
        var file = dir.resolve(id+".json");
        var data = new Storage.Data();
        data.places.put("home",BASE);
        data.places.put("other",BASE);
        check(!data.rename("home","other") && data.places.size()==2,"rename collision");
        check(data.rename("home","base") && !data.places.containsKey("home"),"rename");
        data.last = BASE;
        data.muted = true;
        data.travelUntil = 93;
        Storage.save(file,id.toString(),data.freeze());
        var first = data.freeze();
        data.requestUntil = 45;
        Storage.save(file,id.toString(),data.freeze());
        check(Storage.load(file,id.toString()).freeze().equals(data.freeze()),"round trip");
        rejects(() -> Storage.load(file,UUID.randomUUID().toString()),"owner mismatch");
        Files.writeString(file,"truncated");
        check(Storage.load(file,id.toString()).freeze().equals(first),"backup restored");
        Files.write(file,new byte[]{(byte)0x80});
        check(Storage.load(file,id.toString()).freeze().equals(first),"malformed UTF-8 recovery");
        Files.move(file,Path.of(file+".tmp"));
        check(Storage.load(file,id.toString()).freeze().equals(first),"interrupted first write");
        try (Storage server = new Storage(dir)) {
            server.join(id);
            for (int i=0;i<500 && (server.player(id)==null || server.world()==null);i++) {
                server.tick(i);
                Thread.sleep(5);
            }
            check(server.player(id)!=null && server.world()!=null,"async load");
            var user = server.player(id);
            user.randomUntil = 123;
            user.dirty = true;
            server.tick(501);
            server.leave(id);
            server.join(id);
            check(server.player(id)==user,"fast reconnect");
            user.randomUntil = 456;
            user.dirty = true;
            server.world().last = BASE;
            server.world().places.put("warp",BASE);
            server.world().dirty = true;
        }
        check(Storage.load(file,id.toString()).randomUntil == 456,"shutdown flush");
        var world = Storage.load(dir.resolve("world.json"),"world");
        check(world.last.equals(BASE) && world.places.get("warp").equals(BASE),"spawn and warps");
        Files.writeString(file,"broken");
        Files.writeString(Path.of(file+".bak"),"broken");
        rejects(() -> Storage.load(file,id.toString()),"never blank corrupt state");
    }
}
