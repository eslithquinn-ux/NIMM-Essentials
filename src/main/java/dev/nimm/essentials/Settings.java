package dev.nimm.essentials;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.regex.Pattern;

final class Settings {
    static final Gson JSON = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
    static final Pattern NAME = Pattern.compile("[a-z0-9_-]{1,32}");
    private static final Pattern COLOR = Pattern.compile("#[0-9a-fA-F]{6}");
    int homes = 5, warmup = 3, cooldown = 30, requestExpiry = 60, requestCooldown = 10;
    int rtpMin = 500, rtpMax = 5000, rtpCooldown = 60, rtpAttempts = 12;
    int maxIncomingRequests = 5, maxChunkLoads = 4;
    boolean cancelOnMove = true, cancelOnDamage = true, crossDimension = true, deathBack = false;
    String rtpDimension = "minecraft:overworld";
    List<Integer> homeLimits = List.of(1, 3, 5, 10, 15, 20, 25, 50, 100);
    Set<String> denyIncoming = Set.of(), denyOutgoing = Set.of(), instanceDimensions = Set.of();
    boolean allowWithinSession = false;
    Set<String> requiredMods = Set.of();
    Set<String> privateWarps = Set.of();
    String prefix = "#87E8D3✦ #EBF2FF";
    Map<String,String> messages = defaults();

    private static Map<String,String> defaults() {
        var m = new TreeMap<String,String>();
        m.put("loading", "Travel data is not ready. Try again shortly.");
        m.put("permission", "#FF938CYou do not have permission.");
        m.put("admin", "Use a player or the server console.");
        m.put("disabled", "#FF938CTravel is unavailable. Check the server log.");
        m.put("busy", "You already have a teleport in progress.");
        m.put("cooldown", "Please wait {0}s.");
        m.put("countdown", "#87E8D3Teleporting in {0}s");
        m.put("search", "Checking the destination…");
        m.put("cancelled", "Teleport cancelled.");
        m.put("moved", "Teleport cancelled because you moved.");
        m.put("damage", "Teleport cancelled because you took damage.");
        m.put("done", "Teleported.");
        m.put("unsafe", "#FF938CNo safe landing was found.");
        m.put("blocked", "That route or destination is restricted.");
        m.put("battle", "Travel is unavailable during a battle or encounter.");
        m.put("state", "You cannot travel in your current state.");
        m.put("claim", "You cannot travel to this claim.");
        m.put("invalid", "Use 1–32 letters, numbers, underscores or hyphens.");
        m.put("exists", "That name is already in use.");
        m.put("missing", "Destination not found or changed.");
        m.put("limit", "Your home limit is {0}.");
        m.put("saved", "Saved {0}.");
        m.put("deleted", "Deleted {0}.");
        m.put("renamed", "Renamed {0} to {1}.");
        m.put("empty", "No destinations available.");
        m.put("page", "Page {0} of {1}");
        m.put("next", "#87E8D3[Next]");
        m.put("entry", "#87E8D3[{0}] ");
        m.put("offline", "That player is unavailable.");
        m.put("self", "Choose another player.");
        m.put("pending", "A request is already pending or the inbox is full.");
        m.put("sent", "Request sent to {0}.");
        m.put("tpa", "{0} requests to teleport to you. Expires in {1}s. ");
        m.put("tpahere", "{0} invites you to teleport to them. Expires in {1}s. ");
        m.put("accept", "#87E8D3[Accept] ");
        m.put("deny", "#FF938C[Deny]");
        m.put("accepted", "Request accepted.");
        m.put("expired", "Teleport request expired.");
        m.put("closed", "Teleport request cancelled or denied.");
        m.put("many", "Multiple requests. Specify the sender.");
        m.put("none", "No matching request.");
        m.put("enabled", "Incoming requests enabled.");
        m.put("muted", "Incoming requests disabled.");
        m.put("reload", "Travel settings reloaded.");
        m.put("reloadFailed", "Settings could not be loaded. Check the server log.");
        m.put("reloading", "Reloading travel settings…");
        m.put("version", "Nimm Essentials {0}");
        return m;
    }

    static Settings load(Path file) throws IOException {
        if (Files.notExists(file)) {
            Storage.atomic(file, JSON.toJson(new Settings()));
        }
        JsonObject obj = JsonParser.parseString(Files.readString(file)).getAsJsonObject();
        JsonObject expected = JSON.toJsonTree(new Settings()).getAsJsonObject();
        for (String key : obj.keySet()) {
            var v = obj.get(key);
            var e = expected.get(key);
            if (e == null || v.isJsonNull() || e.isJsonPrimitive() &&
                (!v.isJsonPrimitive() || e.getAsJsonPrimitive().isBoolean() != v.getAsJsonPrimitive().isBoolean()
                    || e.getAsJsonPrimitive().isNumber() != v.getAsJsonPrimitive().isNumber()))
                throw new IOException("Unknown or invalid setting " + key);
        }
        Settings s = JSON.fromJson(obj, Settings.class);
        s.validate();
        return s;
    }

    void validate() {
        for (int i : new int[]{warmup,cooldown,requestCooldown,rtpCooldown})
            if (i < 0 || i > 86400) throw new IllegalArgumentException("Invalid time");
        if (warmup > 120 || requestExpiry < 1 || requestExpiry > 600 || homes < 0 ||
            homeLimits.size() > 64 || homeLimits.stream().anyMatch(i -> i < 0) ||
            maxIncomingRequests < 1 || maxIncomingRequests > 20 || maxChunkLoads < 1 || maxChunkLoads > 16 ||
            rtpAttempts < 1 || rtpAttempts > 64 || rtpMin < 0 || rtpMax <= rtpMin || rtpMax > 29_999_980)
            throw new IllegalArgumentException("Invalid travel limits");
        for (Set<String> ids : List.of(denyIncoming, denyOutgoing, instanceDimensions, Set.of(rtpDimension)))
            for (String id : ids) if (!id.contains(":") || ResourceLocation.tryParse(id) == null)
                throw new IllegalArgumentException("Invalid dimension " + id);
        for (String mod : requiredMods)
            if (!Hooks.MODS.contains(mod)) throw new IllegalArgumentException("Unknown integration " + mod);
        for (String name : privateWarps)
            if (!NAME.matcher(name).matches()) throw new IllegalArgumentException("Bad warp name");
        var all = defaults();
        messages.replace("version","Nimm Essentials 0.1.0-alpha",all.get("version"));
        messages.forEach((key,value) -> {
            if (!all.containsKey(key) || value == null || value.length() > 512)
                throw new IllegalArgumentException("Invalid message " + key);
            all.put(key,value);
        });
        messages = all;
    }

    MutableComponent text(String key, Object... args) {
        return format(prefix + messages.get(key), args);
    }

    MutableComponent button(String key, String command, Object... args) {
        return format(messages.get(key), args).withStyle(s ->
            s.withClickEvent(new ClickEvent(ClickEvent.Action.RUN_COMMAND, "/nimmessentials:" + command)));
    }

    private static MutableComponent format(String value, Object... args) {
        for (int i=0; i<args.length; i++) value = value.replace("{" + i + "}", String.valueOf(args[i]));
        var out = Component.empty();
        var match = COLOR.matcher(value);
        int start = 0, rgb = 0xEBF2FF;
        while (match.find()) {
            if (match.start() > start) out.append(Component.literal(value.substring(start,match.start())).withColor(rgb));
            rgb = Integer.parseInt(match.group().substring(1),16);
            start = match.end();
        }
        return out.append(Component.literal(value.substring(start)).withColor(rgb));
    }
}
