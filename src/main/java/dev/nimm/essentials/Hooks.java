package dev.nimm.essentials;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.neoforged.fml.ModList;

import java.lang.reflect.Method;
import java.util.*;

/** Resolve optional APIs once, without initializing absent mods or bundling their classes. */
final class Hooks {
    static final Set<String> MODS = Set.of("luckperms","openpartiesandclaims","cobblemon","cobblesafari");
    private static final String LP = "net.luckperms.api.";
    private static final String PAC = "xaero.pac.common.server.";
    private final Set<String> installed;
    private Method battle, serverApi, protection, access, provider, users, user, cache, permissions, check;
    private Safari safari;

    Hooks(Set<String> mods) throws ReflectiveOperationException {
        installed = Set.copyOf(mods);
        if (mods.contains("cobblemon"))
            battle = method("com.cobblemon.mod.common.battles.BattleRegistry","getBattleByParticipatingPlayer",ServerPlayer.class);
        if (mods.contains("openpartiesandclaims")) {
            serverApi = method(PAC+"api.OpenPACServerAPI","get",MinecraftServer.class);
            protection = method(PAC+"api.OpenPACServerAPI","getChunkProtection");
            access = method(PAC+"claims.protection.api.IChunkProtectionAPI","hasChunkAccess",
                Entity.class,ResourceLocation.class,int.class,int.class);
        }
        if (mods.contains("luckperms")) {
            provider = method(LP+"LuckPermsProvider","get");
            users = method(LP+"LuckPerms","getUserManager");
            user = method(LP+"model.user.UserManager","getUser",UUID.class);
            cache = method(LP+"model.PermissionHolder","getCachedData");
            permissions = method(LP+"cacheddata.CachedDataManager","getPermissionData");
            check = method(LP+"cacheddata.CachedPermissionData","checkPermission",String.class);
        }
        if (mods.contains("cobblesafari")) safari = new Safari();
    }

    static Hooks detect(Settings config) throws ReflectiveOperationException {
        Set<String> mods = new HashSet<>();
        for (String id : MODS) {
            var mod = ModList.get().getModContainerById(id);
            if (mod.isPresent()) {
                String version = mod.get().getModInfo().getVersion().toString();
                NimmEssentials.LOG.info("Binding {} {}",id,version);
                if (id.equals("cobblesafari") && !version.equals("0.4.1"))
                    throw new IllegalStateException("Unsupported CobbleSafari session API " + version);
                mods.add(id);
            } else {
                NimmEssentials.LOG.warn("Optional {} absent. Its integration is inactive.",id);
                if (config.requiredMods.contains(id)) throw new IllegalStateException("Required integration missing: "+id);
            }
        }
        return new Hooks(mods);
    }

    static Method method(String type,String name,Class<?>... params) throws ReflectiveOperationException {
        return Class.forName(type,false,Hooks.class.getClassLoader()).getMethod(name,params);
    }

    static Object call(Method method,Object receiver,Object... args) {
        try { return method.invoke(receiver,args); }
        catch (ReflectiveOperationException | IllegalArgumentException e) {
            throw new IllegalStateException("Integration failed at "+method,e);
        }
    }

    boolean allowed(ServerPlayer player,String node,boolean fallback) {
        if (!installed.contains("luckperms")) return fallback;
        Object account = call(user,call(users,call(provider,null)),player.getUUID());
        if (account == null) return false;
        Object data = call(permissions,call(cache,account));
        return decide(((Enum<?>)call(check,data,"nimm.essentials."+node)).name(),fallback);
    }

    static boolean decide(String state,boolean fallback) {
        return switch (state) {
            case "TRUE" -> true;
            case "UNDEFINED" -> fallback;
            default -> false;
        };
    }

    boolean command(ServerPlayer p,String cmd) {
        boolean admin = TravelCommands.ADMIN.contains(cmd);
        return allowed(p,"command."+cmd,admin ? allowed(p,"admin",p.hasPermissions(2)) : true);
    }

    boolean warp(ServerPlayer p,String name,Settings config) {
        return allowed(p,"warp."+name,!config.privateWarps.contains(name));
    }

    int homeLimit(ServerPlayer p,Settings config) {
        if (allowed(p,"homes.unlimited",false)) return Integer.MAX_VALUE;
        return config.homeLimits.stream().filter(n -> allowed(p,"homes.limit."+n,false))
            .mapToInt(Integer::intValue).max().orElse(config.homes);
    }

    boolean occupied(ServerPlayer p) {
        return battle != null && call(battle,null,p) != null || safari != null && safari.occupied(p);
    }

    boolean access(ServerPlayer p,ResourceLocation dim,int chunkX,int chunkZ) {
        return access == null || (boolean)call(access,call(protection,call(serverApi,null,p.getServer())),p,dim,chunkX,chunkZ);
    }

    boolean managed(String id, Settings settings) {
        return settings.instanceDimensions.contains(id) || id.startsWith("cobblesafari:")
            || safari != null && safari.managed(id);
    }

    boolean live(ServerPlayer p, String dim, BlockPos pos) {
        return safari != null && safari.live(p,dim,pos);
    }

    Runnable departure(ServerPlayer p,String target) {
        if (safari == null || p.level().dimension().location().toString().equals(target)) return () -> {};
        return safari.departure(p);
    }
}
