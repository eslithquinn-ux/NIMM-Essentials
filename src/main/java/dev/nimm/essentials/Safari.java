package dev.nimm.essentials;

import java.lang.reflect.Method;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import static dev.nimm.essentials.Hooks.*;

/** CobbleSafari 0.4.1. No synthetic portal entries, timer grants or forced instance destruction. */
final class Safari {
    private static final String ROOT = "maxigregrze.cobblesafari.";
    private static final String TIMER = ROOT+"manager.TimerManager";
    private static final String DATA = ROOT+"data.PlayerTimerData";
    private static final String SAVED = ROOT+"data.DungeonPositionSavedData";
    private static final String INSTANCE = ROOT+"data.DungeonInstanceRecord";
    private static final String DUNGEON = ROOT+"dungeon.";
    private static final Class<?> PLAYER = ServerPlayer.class, SERVER = MinecraftServer.class;

    private final Method scope = method(TIMER,"currentScope",PLAYER);
    private final Class<?> scopeType = scope.getReturnType();
    private final Method scopeId = scopeType.getMethod("scopeId");
    private final Method current = method(TIMER,"session",PLAYER,scopeType);
    private final Method live = method(TIMER,"isScopeLive",scopeType);
    private final Method timed = method(ROOT+"config.SafariTimerConfig","hasDimensionTimer",String.class);
    private final Method dungeon = method(DUNGEON+"DungeonDimensions","isDungeonDimension",String.class);
    private final Method instanced = method(TIMER,"isInstancedDimension",String.class);
    private final Method paused = method(TIMER,"pauseAllTimers",PLAYER);
    private final Method active = method(DATA,"isActive");
    private final Method expired = method(DATA,"isExpired");
    private final Method evacuate = method(DATA,"isNeedsEvacuation");
    private final Method parent = method(DATA,"getParentScopeId");
    private final Method remaining = method(DATA,"setRemainingTicks",int.class);
    private final Method save = method(TIMER,"savePlayerData",PLAYER,current.getReturnType());
    private final Method sync = method(TIMER,"syncToClient",PLAYER,current.getReturnType(),boolean.class);
    private final Method positions = method(SAVED,"get",SERVER);
    private final Method instance = method(SAVED,"getInstance",UUID.class);
    private final Method closed = method(INSTANCE,"entranceClosed");
    private final Method deleting = method(INSTANCE,"pendingDeletion");
    private final Method contains = method(INSTANCE,"containsColumn",BlockPos.class);
    private final Method dimension = method(INSTANCE,"dimensionId");
    private final Method settle = method(DUNGEON+"sub.SubDungeonManager","settle",SERVER,PLAYER,scopeType);
    private final Method release = method(DUNGEON+"DungeonInstanceCleanup","maybeReleaseInstance",SERVER,UUID.class);
    private final Method clear = method(DUNGEON+"DungeonTeleportHandler","clearPlayerData",UUID.class);
    private final Method drone = method(ROOT+"safari.SafariDroneExitHandler","clear",UUID.class);
    private final Method boss = method(ROOT+"csboss.BossBattleManager","isParticipant",UUID.class);
    private final Method ride = method(ROOT+"warpride.WarpRideManager","getSession",UUID.class);
    private final Method countdown = method(DUNGEON+"DungeonTeleportCountdown","isTeleporting",UUID.class);
    private final Method confirming = method(DUNGEON+"DungeonTpAcceptHandler","hasPendingConfirmation",UUID.class);
    private final Method room = method(ROOT+"unionroom.UnionRoomManager","isInUnionRoom",PLAYER);

    Safari() throws ReflectiveOperationException {}

    boolean occupied(ServerPlayer p) {
        UUID id = p.getUUID();
        return (boolean)call(boss,null,id) || call(ride,null,id) != null || (boolean)call(countdown,null,id)
            || (boolean)call(confirming,null,id) || (boolean)call(room,null,p);
    }

    boolean managed(String dim) {
        return (boolean)call(timed,null,dim) || (boolean)call(dungeon,null,dim);
    }

    boolean live(ServerPlayer p,String dim,BlockPos pos) {
        if (!dim.equals(p.level().dimension().location().toString())) return false;
        Object key = call(scope,null,p);
        if (key == null) return false;
        Object data = call(current,null,p,key);
        if (data == null || !(boolean)call(active,data) || (boolean)call(expired,data)
            || (boolean)call(evacuate,data)) return false;
        String id = (String)call(scopeId,key);
        if (id == null) return !(boolean)call(instanced,null,dim);
        if (!(boolean)call(live,null,key)) return false;
        Object record = call(instance,call(positions,null,p.getServer()),UUID.fromString(id));
        return record != null && dim.equals(call(dimension,record)) && !(boolean)call(closed,record)
            && !(boolean)call(deleting,record) && (boolean)call(contains,record,pos)
            && (boolean)call(contains,record,p.blockPosition());
    }

    Runnable departure(ServerPlayer p) {
        String dim = p.level().dimension().location().toString();
        if (!dim.startsWith("cobblesafari:") && !managed(dim)) return () -> {};
        Object key = call(scope,null,p);
        Object data = key == null ? null : call(current,null,p,key);
        String raw = key == null ? null : (String)call(scopeId,key);
        UUID id = raw == null ? null : UUID.fromString(raw);
        MinecraftServer server = p.getServer();
        Object record = id == null ? null : call(instance,call(positions,null,server),id);
        boolean nested = data != null && call(parent,data) != null;
        boolean terminal = nested || id != null && (record == null || (boolean)call(closed,record)
            || (boolean)call(deleting,record));
        // Resolve the original scope before moving. Only a confirmed transfer may consume it.
        return () -> {
            if (nested) call(settle,null,server,p,key);
            call(paused,null,p);
            if (terminal && data != null) {
                call(remaining,data,0);
                call(save,null,p,data);
                call(sync,null,p,data,false);
            }
            call(drone,null,p.getUUID());
            call(clear,null,p.getUUID());
            if (id != null) call(release,null,server,id);
            if (data != null && (boolean)call(active,data)) throw new IllegalStateException("Safari timer still active after exit");
        };
    }
}
