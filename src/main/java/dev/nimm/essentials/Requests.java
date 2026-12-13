package dev.nimm.essentials;

import java.util.*;
import java.util.function.Consumer;

/** Server-thread only. One outbound request per online sender, bounded recipient indexes. */
final class Requests {
    record Request(UUID from, UUID to, boolean here, long expires) {
        UUID mover() { return here ? to : from; }
        UUID target() { return here ? from : to; }
        String command() { return here ? "tpahere" : "tpa"; }
    }
    private final Map<UUID,Request> sent = new HashMap<>();
    private final Map<UUID,Map<UUID,Request>> inbox = new HashMap<>();

    Collection<Request> incoming(UUID to) {
        return List.copyOf(inbox.getOrDefault(to,Map.of()).values());
    }

    boolean offer(Request request,int cap) {
        if (request.from.equals(request.to) || sent.containsKey(request.from)
            || inbox.getOrDefault(request.to,Map.of()).size() >= cap) return false;
        sent.put(request.from,request);
        inbox.computeIfAbsent(request.to,k -> new HashMap<>()).put(request.from,request);
        return true;
    }

    Request select(UUID to,UUID from,long now) {
        var entries = inbox.get(to);
        if (entries == null) return null;
        if (from == null && entries.size() != 1) throw new Travel.Rejected("many");
        var r = from == null ? entries.values().iterator().next() : entries.get(from);
        if (r == null || r.expires <= now) return null;
        return r;
    }

    Request remove(UUID from) {
        var r = sent.remove(from);
        if (r != null) {
            var pending = inbox.get(r.to);
            pending.remove(from);
            if (pending.isEmpty()) inbox.remove(r.to);
        }
        return r;
    }

    void leave(UUID id,Consumer<Request> notify) {
        Request r = remove(id);
        if (r != null) notify.accept(r);
        for (var entry : incoming(id)) notify.accept(remove(entry.from));
    }

    void expire(long now,Consumer<Request> notify) {
        for (var r : List.copyOf(sent.values())) if (now >= r.expires) notify.accept(remove(r.from));
    }

    void clear() { sent.clear(); inbox.clear(); }
}
