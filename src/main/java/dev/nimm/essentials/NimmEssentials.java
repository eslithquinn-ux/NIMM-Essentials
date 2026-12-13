package dev.nimm.essentials;

import com.mojang.logging.LogUtils;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.storage.LevelResource;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.loading.FMLPaths;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartingEvent;
import net.neoforged.neoforge.event.server.ServerStoppingEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

@Mod(value = "nimm_essentials", dist = Dist.DEDICATED_SERVER)
public final class NimmEssentials {
    static final Logger LOG = LogUtils.getLogger();
    Settings settings = new Settings();
    final String version;
    Travel travel;
    private Storage storage;
    private CompletableFuture<Settings> loading;
    private UUID reloadPlayer;
    private long tick;

    public NimmEssentials(IEventBus modBus, ModContainer container) {
        version = container.getModInfo().getVersion().toString();
        LuckPermsLogin.install(modBus);
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(EventPriority.LOWEST,new TravelCommands(this)::register);
        bus.addListener(this::start);
        bus.addListener(this::stop);
        bus.addListener(this::tick);
        bus.addListener(this::login);
        bus.addListener(this::logout);
        bus.addListener(this::damage);
        bus.addListener(EventPriority.LOWEST,this::death);
    }

    private void start(ServerStartingEvent event) {
        tick = 0;
        settings = new Settings();
        storage = new Storage(event.getServer().getWorldPath(LevelResource.ROOT).resolve("nimm_essentials"));
        reload(null);
    }

    void reload(CommandSourceStack source) {
        Travel.require(storage != null,"loading");
        Travel.require(loading == null,"reloading");
        reloadPlayer = source != null && source.getEntity() instanceof ServerPlayer p ? p.getUUID() : null;
        loading = storage.settings(FMLPaths.CONFIGDIR.get().resolve("nimm_essentials.json"));
    }

    private void apply(MinecraftServer server) {
        String result = "reloadFailed";
        try {
            Settings next = loading.join();
            Hooks hooks = Hooks.detect(next);
            if (travel != null) travel.close();
            settings = next;
            travel = new Travel(server,storage,next,hooks);
            result = "reload";
            LOG.info("Nimm Essentials travel ready");
        } catch (Exception | LinkageError failure) {
            LOG.error("Travel configuration rejected. Keeping previous settings if available.",failure);
        } finally {
            loading = null;
            if (reloadPlayer != null) {
                var player = server.getPlayerList().getPlayer(reloadPlayer);
                if (player != null) player.sendSystemMessage(settings.text(result));
                reloadPlayer = null;
            }
        }
    }

    void fault(Throwable failure) {
        LOG.error("Travel suspended after a safety check failed. Fix the integration and reload.",failure);
        Travel previous = travel;
        travel = null;
        if (previous != null) previous.close();
    }

    private void tick(ServerTickEvent.Post event) {
        if (storage == null) return;
        storage.tick(++tick);
        if (loading != null && loading.isDone()) apply(event.getServer());
        try { if (travel != null) travel.tick(tick); }
        catch (RuntimeException | LinkageError error) { fault(error); }
    }

    private void login(PlayerEvent.PlayerLoggedInEvent event) {
        if (storage != null && event.getEntity() instanceof ServerPlayer p) storage.join(p.getUUID());
    }

    private void logout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (storage == null || !(event.getEntity() instanceof ServerPlayer p)) return;
        if (travel != null) travel.disconnect(p.getUUID());
        storage.leave(p.getUUID());
    }

    private void damage(LivingDamageEvent.Post event) {
        if (travel != null && settings.cancelOnDamage && event.getEntity() instanceof ServerPlayer p
            && event.getNewDamage() > 0) travel.interrupt(p.getUUID(),"damage");
    }

    private void death(LivingDeathEvent event) {
        if (travel == null || !(event.getEntity() instanceof ServerPlayer p)) return;
        try { travel.died(p); }
        catch (RuntimeException | LinkageError error) { fault(error); }
    }

    private void stop(ServerStoppingEvent event) {
        try { if (travel != null) travel.close(); }
        finally {
            if (storage != null) storage.close();
            travel = null;
            storage = null;
            loading = null;
            reloadPlayer = null;
        }
    }
}
