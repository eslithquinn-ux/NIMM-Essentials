package dev.nimm.essentials;

import com.mojang.authlib.GameProfile;
import io.netty.channel.embedded.EmbeddedChannel;
import java.util.UUID;
import net.minecraft.network.Connection;
import net.minecraft.network.protocol.PacketFlow;
import net.minecraft.server.network.CommonListenerCookie;
import net.minecraft.core.BlockPos;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder("minecraft")
@PrefixGameTestTemplate(false)
public final class TravelGameTest {
    private static int run(ServerPlayer player,String command) {
        try {
            return player.getServer().getCommands().getDispatcher().execute(command,player.createCommandSourceStack());
        } catch (Exception e) {
            throw new IllegalStateException(command,e);
        }
    }

    private static void place(ServerPlayer player,BlockPos pos) {
        player.teleportTo(pos.getX()+.5,pos.getY(),pos.getZ()+.5);
    }

    private static ServerPlayer join(GameTestHelper h,String name,boolean admin) {
        var cookie = CommonListenerCookie.createInitial(new GameProfile(UUID.nameUUIDFromBytes((System.identityHashCode(h.getLevel().getServer())+"-"+name).getBytes(java.nio.charset.StandardCharsets.UTF_8)),name),false);
        var server = h.getLevel().getServer();
        var player = new ServerPlayer(server,h.getLevel(),cookie.gameProfile(),cookie.clientInformation()) {
            @Override public void sendSystemMessage(net.minecraft.network.chat.Component msg,boolean overlay) {
                if (msg.getString().contains("✦")) NimmEssentials.LOG.info("GameTest {} {}",name,msg.getString());
                super.sendSystemMessage(msg,overlay);
            }
            @Override protected int getPermissionLevel() { return admin ? 2 : 0; }
        };
        Connection connection = new Connection(PacketFlow.SERVERBOUND);
        new EmbeddedChannel(connection);
        net.neoforged.neoforge.network.registration.NetworkRegistry.configureMockConnection(connection);
        TravelGameTestLogin.negotiate(server,connection,cookie);
        try { server.getPlayerList().placeNewPlayer(connection,player,cookie); }
        catch (RuntimeException failure) {
            NimmEssentials.LOG.error("GameTest login failed for {}",name,failure);
            throw failure;
        }
        return player;
    }

    @GameTest(template = "bastion/mobs/empty", timeoutTicks = 1500)
    public static void home(GameTestHelper h) {
        // GameTestServer can run 500 ticks per second. Pace only this fixture so
        // real async world generation gets time before the test ticket expires.
        h.onEachTick(() -> {
            if (h.getTick() >= 110) java.util.concurrent.locks.LockSupport.parkNanos(15_000_000L);
        });
        var player = join(h,"NimmHome",false);
        var guest = join(h,"NimmGuest",false);
        var host = join(h,"NimmHost",false);
        var admin = join(h,"NimmAdmin",true);
        TravelGameTestLogin.permissions(guest,host);
        if (TravelGameTestLogin.enabled()) h.runAtTickTime(265,() -> {
            var previous = TravelGameTestLogin.session(guest);
            guest.getServer().getPlayerList().remove(guest);
            var returning = join(h,"NimmGuest",false);
            h.assertTrue(guest.getUUID().equals(returning.getUUID()),"same account");
            h.assertTrue(previous != TravelGameTestLogin.session(returning),"fresh session after reconnect");
            TravelGameTestLogin.permissions(returning,host);
            NimmEssentials.LOG.info("LuckPerms reconnect passed");
            try { TravelGameTestLogin.respawn(returning); }
            catch (RuntimeException failure) {
                NimmEssentials.LOG.error("GameTest respawn failed",failure);
                throw failure;
            }
        });
        var home = h.absolutePos(new BlockPos(2,3,2));
        var away = home.offset(5,0,0);
        for (var pos : new BlockPos[]{home,away}) {
            h.getLevel().setBlockAndUpdate(pos.below(),Blocks.STONE.defaultBlockState());
            for (int i=0;i<3;i++) h.getLevel().setBlockAndUpdate(pos.above(i),Blocks.AIR.defaultBlockState());
        }
        place(player,home);
        place(guest,away);
        place(host,away);
        place(admin,away);
        h.runAtTickTime(25,() -> {
            h.assertTrue(run(guest,"setspawn")==0,"admin fallback");
            h.assertTrue(run(admin,"setspawn")==1,"admin spawn");
        });
        h.runAtTickTime(33,() -> h.assertTrue(run(admin,"setwarp shop")==1,"setwarp"));
        h.runAtTickTime(39,() -> h.assertTrue(run(admin,"renamewarp shop market")==1,"renamewarp"));
        h.runAtTickTime(45,() -> h.assertTrue(run(guest,"warps")==1,"warps"));
        h.runAtTickTime(51,() -> h.assertTrue(run(admin,"delwarp market")==1,"delwarp"));
        h.runAtTickTime(58,() -> h.assertTrue(run(admin,"rtp")==1,"start random teleport"));
        h.runAtTickTime(55,() -> h.assertTrue(run(host,"tpatoggle")==1,"mute"));
        h.runAtTickTime(61,() -> h.assertTrue(run(guest,"tpa NimmHost")==0,"reject muted request"));
        h.runAtTickTime(68,() -> h.assertTrue(run(host,"tpatoggle")==1,"unmute"));
        h.runAtTickTime(143,() -> place(host,home));
        h.runAtTickTime(145,() -> h.assertTrue(run(guest,"tpa NimmHost")==1,"request"));
        h.runAtTickTime(151,() -> h.assertTrue(run(host,"tpaccept NimmGuest")==1,"accept"));
        h.runAtTickTime(158,() -> h.assertTrue(run(host,"tpaccept")==0,"single use"));
        h.runAtTickTime(225,() -> h.assertTrue(guest.blockPosition().equals(home),"TPA arrival"));
        h.runAtTickTime(20,() -> h.assertTrue(run(player,"sethome Camp") == 1,"create home"));
        h.runAtTickTime(26,() -> h.assertTrue(run(player,"sethome camp") == 0,"block replacement"));
        h.runAtTickTime(32,() -> h.assertTrue(run(player,"renamehome camp base") == 1,"rename"));
        h.runAtTickTime(38,() -> h.assertTrue(run(player,"homes") == 1,"list"));
        h.runAtTickTime(44,() -> {
            place(player,away);
            h.assertTrue(run(player,"home base") == 1,"start warmup");
        });
        h.runAtTickTime(50,() -> place(player,away.above()));
        h.runAtTickTime(60,() -> {
            place(player,away);
            h.assertTrue(run(player,"nimmessentials:home base") == 1,"movement cancelled previous warmup");
        });
        h.runAtTickTime(71,() -> h.getLevel().setBlockAndUpdate(home.above(),Blocks.STONE.defaultBlockState()));
        h.runAtTickTime(140,() -> {
            h.assertTrue(player.blockPosition().equals(away),"reject new hazard at execution");
            h.getLevel().setBlockAndUpdate(home.above(),Blocks.AIR.defaultBlockState());
            h.assertTrue(run(player,"home base") == 1,"retry after hazard");
        });
        h.runAtTickTime(170,() -> h.assertTrue(player.blockPosition().equals(away),"respect warmup"));
        h.runAtTickTime(220,() -> {
            h.assertTrue(player.blockPosition().equals(home),"arrive safely");
            h.assertTrue(run(player,"back") == 0,"cooldown applies to back");
        });
        h.runAtTickTime(230,() -> {
            h.assertTrue(run(player,"delhome base") == 1,"delete home");
        });
        h.runAtTickTime(330,() -> h.succeedWhen(() -> {
            h.assertTrue(Landing.inRadius(new Settings(),LocationData.capture(admin)),"RTP in annulus");
            h.assertTrue(run(admin,"rtp") == 0,"RTP cooldown");
        }));
    }
}
