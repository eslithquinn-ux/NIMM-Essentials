package dev.nimm.essentials;

import java.util.Objects;
import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.attachment.AttachmentType;
import net.neoforged.neoforge.capabilities.EntityCapability;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.OnDatapackSyncEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;

/** LP 5.4.140 expects the object it initializes at login to survive later queries.
 * NeoForge queries the provider every time and this LP version creates a fresh object.
 * Keep only LP's own capability on the player, never a permission or a UUID cache.
 */
final class LuckPermsLogin {
    private static final AttachmentType<LuckPermsLogin> SESSION = AttachmentType.builder(LuckPermsLogin::new).build();
    private Object instance;
    private boolean resolving;
    private LuckPermsLogin previous;
    private volatile Object handoff;

    static void install(IEventBus bus) {
        var lp = ModList.get().getModContainerById("luckperms");
        if (lp.isEmpty() || !"5.4.140".equals(lp.get().getModInfo().getVersion().toString())) return;
        var types = DeferredRegister.create(NeoForgeRegistries.ATTACHMENT_TYPES, "nimm_essentials");
        types.register("luckperms_session", () -> SESSION);
        types.register(bus);
        bus.addListener(EventPriority.HIGHEST, LuckPermsLogin::register);
    }

    @SuppressWarnings("unchecked")
    private static void register(RegisterCapabilitiesEvent event) {
        EntityCapability<Object, Void> capability;
        try {
            Class<?> api = Class.forName("me.lucko.luckperms.neoforge.capabilities.UserCapability");
            capability = (EntityCapability<Object, Void>) api.getField("CAPABILITY").get(null);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Cannot resolve LuckPerms 5.4.140 user capability", e);
        }
        if (event.isEntityRegistered(capability, EntityType.PLAYER)) {
            throw new IllegalStateException("Unexpected existing LuckPerms provider. Check mod order and duplicate login fixes.");
        }
        event.registerEntity(capability, EntityType.PLAYER, (player, ignored) ->
            player instanceof ServerPlayer serverPlayer ? player.getData(SESSION).resolve(serverPlayer, capability) : null);
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (OnDatapackSyncEvent sync) -> {
            // PlayerList sends the command tree BEFORE PlayerLoggedInEvent. Cobblemon
            // checks its nodes during that send. A global /reload has no joining player.
            var player = sync.getPlayer();
            if (player != null) prepare(player, player.getCapability(capability));
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, (PlayerEvent.Clone clone) -> {
            // LP copies its QueryOptionsCache, whose subject is the OLD player.
            // Rebind after its clone handler so contexts follow the respawned player.
            if (clone.getOriginal().hasData(SESSION) && clone.getEntity() instanceof ServerPlayer player) {
                Object replacement = player.getCapability(capability);
                prepare(player, replacement);
                // PlayerList still resolves this UUID to the old entity during command
                // sync. LP has already invalidated its cache. Bridge that short gap.
                var session = player.getData(SESSION);
                session.previous = clone.getOriginal().getData(SESSION);
                session.previous.handoff = replacement;
            }
        });
        NeoForge.EVENT_BUS.addListener(EventPriority.HIGHEST, (PlayerEvent.PlayerRespawnEvent respawn) -> {
            var player = respawn.getEntity();
            if (!player.hasData(SESSION)) return;
            var session = player.getData(SESSION);
            if (session.previous != null) {
                session.previous.handoff = null;
                session.previous = null;
            }
        });
        NimmEssentials.LOG.info("Enabled per-player LuckPerms 5.4.140 login fix");
    }

    /** The configuration task has already loaded this user. Use the same user and
     * context manager as LP's later login listener, which still runs normally.
     * These public implementation methods are specific to LP NeoForge 5.4.140.
     */
    private static void prepare(ServerPlayer player, Object capability) {
        try {
            String api = "net.luckperms.api.";
            Object lp = Hooks.method(api+"LuckPermsProvider","get").invoke(null);
            Object manager = Hooks.method(api+"LuckPerms","getUserManager").invoke(lp);
            Object account = Hooks.method(api+"model.user.UserManager","getUser",UUID.class)
                .invoke(manager,player.getUUID());
            if (account == null) throw new IllegalStateException("LuckPerms login task did not load the user");
            var cast = account.getClass().getMethod("cast",Class.forName(api+"model.user.User"));
            Object user = cast.invoke(null,account);
            Object plugin = user.getClass().getMethod("getPlugin").invoke(user);
            Object context = plugin.getClass().getMethod("getContextManager").invoke(plugin);
            capability.getClass().getMethod("initialise",cast.getReturnType(),ServerPlayer.class,context.getClass())
                .invoke(capability,user,player,context);
        } catch (ReflectiveOperationException | LinkageError failure) {
            throw new IllegalStateException("Could not initialize LuckPerms 5.4.140 before command sync",failure);
        }
    }

    private synchronized Object resolve(ServerPlayer player, EntityCapability<Object, Void> capability) {
        Object redirect = handoff;
        if (redirect != null) return redirect;
        if (instance != null) return instance;
        // A null result on re-entry passes the first lookup to LP's own factory.
        // No serializer or clone copying. LP initializes the new entity on respawn.
        if (resolving) return null;
        resolving = true;
        try {
            instance = Objects.requireNonNull(player.getCapability(capability), "Missing LuckPerms user provider");
            return instance;
        } finally {
            resolving = false;
        }
    }
}
