package dev.nimm.essentials;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import static net.minecraft.commands.Commands.*;
import static dev.nimm.essentials.Travel.require;

final class TravelCommands {
    static final Set<String> ADMIN = Set.of("setspawn","setwarp","delwarp","renamewarp","reload","version");
    private static final List<String> ROOTS = List.of("home","sethome","homes","delhome","renamehome",
        "spawn","back","rtp","tpa","tpahere","tpaccept","tpdeny","tpacancel","tpatoggle","warp","warps",
        "setspawn","setwarp","delwarp","renamewarp","nimmessentials");
    private static final int PAGE = 10;
    private final NimmEssentials mod;
    TravelCommands(NimmEssentials mod) { this.mod = mod; }

    void register(RegisterCommandsEvent event) {
        var dispatcher = event.getDispatcher();
        for (String cmd : ROOTS) {
            for (String label : List.of(cmd,"nimmessentials:"+cmd)) {
                if (dispatcher.getRoot().getChild(label) != null) {
                    NimmEssentials.LOG.warn("Leaving existing /{} unchanged",label);
                    continue;
                }
                dispatcher.register(build(label,cmd));
            }
        }
    }

    private LiteralArgumentBuilder<CommandSourceStack> build(String label,String cmd) {
        var root = literal(label);
        switch (cmd) {
            case "nimmessentials" -> {
                for (String sub : List.of("version","reload"))
                    root.then(literal(sub).executes(c -> run(c,sub,null,null,1)));
            }
            case "homes","warps" -> root.executes(c -> run(c,cmd,null,null,1))
                .then(argument("page",IntegerArgumentType.integer(1,1_000_000))
                    .executes(c -> run(c,cmd,null,null,IntegerArgumentType.getInteger(c,"page"))));
            case "home","sethome","delhome","renamehome","warp","setwarp","delwarp","renamewarp",
                 "tpa","tpahere","tpaccept","tpdeny" -> {
                var name = argument("name",StringArgumentType.word());
                if (!cmd.startsWith("set")) name.suggests((c,b) -> suggest(c,b,cmd));
                if (cmd.startsWith("rename")) {
                    name.then(argument("newName",StringArgumentType.word()).executes(c ->
                        run(c,cmd,StringArgumentType.getString(c,"name"),StringArgumentType.getString(c,"newName"),1)));
                } else name.executes(c -> run(c,cmd,StringArgumentType.getString(c,"name"),null,1));
                root.then(name);
                if (cmd.equals("home") || cmd.equals("sethome")) root.executes(c -> run(c,cmd,"home",null,1));
                if (cmd.equals("tpaccept") || cmd.equals("tpdeny")) root.executes(c -> run(c,cmd,null,null,1));
            }
            default -> root.executes(c -> run(c,cmd,null,null,1));
        }
        return root;
    }

    private CompletableFuture<Suggestions> suggest(CommandContext<CommandSourceStack> ctx,SuggestionsBuilder out,String cmd) {
        var t = mod.travel;
        var source = ctx.getSource();
        if (t == null || !source.getServer().isSameThread() || !(source.getEntity() instanceof ServerPlayer p))
            return out.buildFuture();
        try {
            if (!t.hooks.command(p,cmd)) return out.buildFuture();
            var id = p.getUUID();
            if (cmd.equals("tpaccept") || cmd.equals("tpdeny")) {
                var names = t.requests.incoming(id).stream().map(r -> t.server.getPlayerList().getPlayer(r.from()))
                    .filter(Objects::nonNull).map(a -> a.getGameProfile().getName()).toList();
                return SharedSuggestionProvider.suggest(names,out);
            }
            if (cmd.startsWith("tp")) return SharedSuggestionProvider.suggest(
                t.server.getPlayerList().getPlayers().stream().filter(a -> a != p && !a.isInvisibleTo(p))
                    .map(a -> a.getGameProfile().getName()).limit(100).toList(),out);
            boolean warp = cmd.endsWith("warp");
            var places = warp ? t.world().places : t.profile(id).places;
            String prefix = out.getRemainingLowerCase();
            return SharedSuggestionProvider.suggest(places.tailMap(prefix).keySet().stream()
                .takeWhile(k -> k.startsWith(prefix)).limit(100)
                .filter(k -> !warp || t.hooks.warp(p,k,t.cfg)).toList(),out);
        } catch (Travel.Rejected ignored) {
            return out.buildFuture();
        } catch (RuntimeException | LinkageError error) {
            mod.fault(error);
            return out.buildFuture();
        }
    }

    static String normalize(String name) {
        require(name != null && Settings.NAME.matcher(name.toLowerCase(Locale.ROOT)).matches(),"invalid");
        return name.toLowerCase(Locale.ROOT);
    }

    private int run(CommandContext<CommandSourceStack> ctx,String cmd,String name,String replacement,int page) {
        var source = ctx.getSource();
        if (!source.getServer().isSameThread()) return 0;
        var p = source.getEntity() instanceof ServerPlayer sp ? sp : null;
        var t = mod.travel;
        try {
            boolean manage = cmd.equals("version") || cmd.equals("reload");
            if (p == null) require(source.getEntity() == null && source.hasPermission(2) &&
                (manage || cmd.equals("delwarp") || cmd.equals("renamewarp")),"admin");
            if (t == null) require(manage && (p == null || p.hasPermissions(2)),"disabled");
            if (p != null && t != null) {
                if (!t.rateLimit(p.getUUID())) return 0;
                require(t.hooks.command(p,cmd),"permission");
            }
            if (manage) {
                if (cmd.equals("reload")) mod.reload(source);
                source.sendSuccess(() -> cmd.equals("version")
                    ? mod.settings.text("version",mod.version) : mod.settings.text("reloading"),false);
            } else if (cmd.equals("delwarp") || cmd.equals("renamewarp")) {
                mutate(t,source,p,cmd,normalize(name),replacement);
            } else {
                require(p != null,"admin");
                execute(t,source,p,cmd,name,replacement,page);
            }
            return 1;
        } catch (Travel.Rejected denied) {
            source.sendFailure(mod.settings.text(denied.getMessage(),denied.args));
        } catch (RuntimeException | LinkageError error) {
            mod.fault(error);
            source.sendFailure(mod.settings.text("disabled"));
        }
        return 0;
    }

    private static void execute(Travel t,CommandSourceStack source,ServerPlayer p,String cmd,String name,String to,int page) {
        UUID id = p.getUUID();
        t.profile(id);
        switch (cmd) {
            case "home","warp" -> t.start(p,cmd,normalize(name));
            case "spawn","back","rtp" -> t.start(p,cmd,null);
            case "homes","warps" -> list(t,p,cmd,page);
            case "setspawn" -> {
                t.canSave(p);
                var world = t.world();
                world.last = LocationData.capture(p);
                world.dirty = true;
                t.tell(id,"saved","spawn");
            }
            case "sethome","setwarp","delhome","renamehome" -> mutate(t,source,p,cmd,normalize(name),to);
            case "tpa","tpahere" -> t.request(p,find(t,name),cmd.equals("tpahere"));
            case "tpaccept","tpdeny" -> t.reply(p,name == null ? null : find(t,name).getUUID(),cmd.equals("tpaccept"));
            case "tpacancel" -> t.cancelRequest(id);
            case "tpatoggle" -> t.toggle(id);
            default -> throw new Travel.Rejected("invalid");
        }
    }

    private static ServerPlayer find(Travel t,String name) {
        var target = t.server.getPlayerList().getPlayerByName(name);
        require(target != null,"offline");
        return target;
    }

    private static void mutate(Travel t,CommandSourceStack source,ServerPlayer p,String cmd,String name,String to) {
        boolean warp = cmd.endsWith("warp");
        var data = warp ? t.world() : t.profile(p.getUUID());
        if (cmd.startsWith("set")) {
            require(!data.places.containsKey(name),"exists");
            if (!warp) {
                int limit = t.hooks.homeLimit(p,t.cfg);
                if (data.places.size() >= limit) throw new Travel.Rejected("limit",limit);
            }
            t.canSave(p);
            data.places.put(name,LocationData.capture(p));
            data.dirty = true;
            source.sendSuccess(() -> t.cfg.text("saved",name),false);
        } else if (cmd.startsWith("del")) {
            require(data.places.remove(name) != null,"missing");
            data.dirty = true;
            source.sendSuccess(() -> t.cfg.text("deleted",name),false);
        } else {
            String next = normalize(to);
            require(data.places.containsKey(name),"missing");
            require(data.rename(name,next),"exists");
            source.sendSuccess(() -> t.cfg.text("renamed",name,next),false);
        }
    }

    private static void list(Travel t,ServerPlayer p,String cmd,int page) {
        boolean warp = cmd.equals("warps");
        var places = warp ? t.world().places : t.profile(p.getUUID()).places;
        int pages = Math.max(1,(places.size()+PAGE-1)/PAGE);
        require(!places.isEmpty() && page <= pages,"empty");
        var message = t.cfg.text("page",page,pages).append(" ");
        for (String key : places.keySet().stream().skip((long)(page-1)*PAGE).limit(PAGE).toList()) {
            if (!warp || t.hooks.warp(p,key,t.cfg))
                message.append(t.cfg.button("entry",(warp ? "warp " : "home ")+key,key));
        }
        if (page < pages) message.append(t.cfg.button("next",cmd+" "+(page+1)));
        p.sendSystemMessage(message);
    }
}
