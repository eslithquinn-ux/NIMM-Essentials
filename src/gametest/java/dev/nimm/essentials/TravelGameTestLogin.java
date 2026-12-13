package dev.nimm.essentials;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.server.network.ConfigurationTask;
import net.minecraft.server.network.ServerConfigurationPacketListenerImpl;
import net.neoforged.fml.ModList;
import net.neoforged.fml.ModLoader;
import net.neoforged.neoforge.capabilities.EntityCapability;
import net.neoforged.neoforge.network.event.RegisterConfigurationTasksEvent;

/** Test-only. Exercise the installed mod's actual async login task before placeNewPlayer. */
final class TravelGameTestLogin {
    private static final String LP = "net.luckperms.api.";

    static boolean enabled() {
        return ModList.get().getModContainerById("luckperms")
            .filter(m -> m.getModInfo().getVersion().toString().equals("5.4.140")).isPresent();
    }

    static void negotiate(MinecraftServer server, Connection connection, CommonListenerCookie cookie) {
        if (!enabled()) return;
        var done = new CompletableFuture<ConfigurationTask.Type>();
        var listener = new ServerConfigurationPacketListenerImpl(server, connection, cookie) {
            @Override public void finishCurrentTask(ConfigurationTask.Type type) { done.complete(type); }
        };
        var tasks = ModLoader.postEventWithReturn(new RegisterConfigurationTasksEvent(listener)).getConfigurationTasks();
        var login = tasks.stream().filter(t -> t.type().id().equals("luckperms:user_login")).findFirst().orElseThrow();
        login.start(listener::send);
        if (!login.type().equals(done.orTimeout(10, TimeUnit.SECONDS).join()))
            throw new AssertionError("Wrong configuration task completed");
        NimmEssentials.LOG.info("LuckPerms login task completed for {}", cookie.gameProfile().getName());
    }

    static Object session(ServerPlayer player) {
        try {
            Class<?> type = Class.forName("me.lucko.luckperms.neoforge.capabilities.UserCapability");
            var capability = (EntityCapability<?, ?>) type.getField("CAPABILITY").get(null);
            Object result = player.getCapability(capability, null);
            if (result == null || result != player.getCapability(capability, null)
                    || type.getMethod("getQueryOptions").invoke(result) == null)
                throw new AssertionError("Missing or unstable LuckPerms session");
            return result;
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("LuckPerms session not initialized", e);
        }
    }

    static void respawn(ServerPlayer previous) {
        Object oldSession = session(previous);
        var player = previous.getServer().getPlayerList().respawn(previous, false,
            net.minecraft.world.entity.Entity.RemovalReason.KILLED);
        player.connection.player = player;
        if (session(player) == oldSession) throw new AssertionError("Session reused at respawn");
        var mode = previous.isCreative() ? net.minecraft.world.level.GameType.SURVIVAL
            : net.minecraft.world.level.GameType.CREATIVE;
        player.setGameMode(mode);
        try {
            Object provider = Hooks.method(LP+"LuckPermsProvider","get").invoke(null);
            Object contexts = Hooks.method(LP+"LuckPerms","getContextManager").invoke(provider);
            Hooks.method(LP+"context.ContextManager","signalContextUpdate",Object.class).invoke(contexts,player);
            Object options = Hooks.method("me.lucko.luckperms.neoforge.capabilities.UserCapability","getQueryOptions")
                .invoke(session(player));
            Object context = Hooks.method(LP+"query.QueryOptions","context").invoke(options);
            if (!(boolean)Hooks.method(LP+"context.ContextSet","contains",String.class,String.class)
                    .invoke(context,"gamemode",mode.getName()))
                throw new AssertionError("Stale gamemode context after respawn");
            NimmEssentials.LOG.info("LuckPerms respawn and gamemode context passed");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }

    static void permissions(ServerPlayer guest, ServerPlayer other) {
        if (!enabled()) return;
        if (session(guest) == session(other)) throw new AssertionError("Shared LuckPerms session");
        try {
            var hooks = new Hooks(Set.of("luckperms"));
            var config = new Settings();
            Object provider = Hooks.method(LP+"LuckPermsProvider","get").invoke(null);
            Object manager = Hooks.method(LP+"LuckPerms","getUserManager").invoke(provider);
            Object user = Hooks.method(LP+"model.user.UserManager","getUser",UUID.class).invoke(manager,guest.getUUID());
            Object data = Hooks.method(LP+"model.PermissionHolder","transientData").invoke(user);
            Class<?> node = Class.forName(LP+"node.Node");
            for (String key : new String[]{"homes.limit.15","warp.locked","command.reload"}) {
                Object builder = Hooks.method(LP+"node.Node","builder",String.class).invoke(null,"nimm.essentials."+key);
                Hooks.method(LP+"node.NodeBuilder","value",boolean.class).invoke(builder,!key.equals("warp.locked"));
                Object entry = Hooks.method(LP+"node.NodeBuilder","build").invoke(builder);
                Hooks.method(LP+"model.data.NodeMap","add",node).invoke(data,entry);
            }
            if (hooks.homeLimit(guest,config) != 15 || hooks.warp(guest,"locked",config)
                    || !hooks.command(guest,"reload") || hooks.command(guest,"setwarp")
                    || !hooks.warp(other,"locked",config) || hooks.command(other,"reload"))
                throw new AssertionError("Wrong LuckPerms grants, denials or isolation");
            NimmEssentials.LOG.info("LuckPerms grants, denials and player isolation passed");
        } catch (ReflectiveOperationException e) {
            throw new AssertionError(e);
        }
    }
}
