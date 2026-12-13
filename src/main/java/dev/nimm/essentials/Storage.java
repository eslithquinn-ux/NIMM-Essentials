package dev.nimm.essentials;

import com.google.gson.Gson;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;

/** Slots are server-thread owned. The disk thread only sees detached snapshots. */
final class Storage implements AutoCloseable {
    private static final Gson JSON = new Gson();
    private static final String WORLD = "world";
    private final Path folder;
    private final ExecutorService io = Executors.newSingleThreadExecutor(r -> new Thread(r,"Nimm travel storage"));
    private final Map<String,Slot> slots = new HashMap<>();

    static final class Data {
        final NavigableMap<String,LocationData> places = new TreeMap<>();
        LocationData last; // player return point or server spawn
        boolean muted;
        long travelUntil, randomUntil, requestUntil;
        boolean dirty;

        Snapshot freeze() {
            return new Snapshot(Map.copyOf(places),last,muted,travelUntil,randomUntil,requestUntil);
        }

        boolean rename(String from, String to) {
            if (!places.containsKey(from) || places.containsKey(to)) return false;
            places.put(to,places.remove(from));
            dirty = true;
            return true;
        }
    }

    record Snapshot(Map<String,LocationData> places, LocationData last, boolean muted,
                    long travelUntil, long randomUntil, long requestUntil) {
        Data thaw() {
            Data d = new Data();
            places.forEach((name,pos) -> {
                if (!Settings.NAME.matcher(name).matches() || !pos.valid()) throw new IllegalArgumentException("Invalid destination");
                d.places.put(name,pos);
            });
            if (last != null && !last.valid()) throw new IllegalArgumentException("Invalid location");
            d.last = last;
            d.muted = muted;
            d.travelUntil = travelUntil;
            d.randomUntil = randomUntil;
            d.requestUntil = requestUntil;
            return d;
        }
    }

    private record FileData(int schema, String owner, String sha256, String json) {}
    private static final class Slot {
        CompletableFuture<Data> read;
        CompletableFuture<Void> write;
        Data data;
        boolean active = true;
        long retry;
    }

    Storage(Path folder) {
        this.folder = folder;
        open(WORLD);
    }

    CompletableFuture<Settings> settings(Path path) {
        return CompletableFuture.supplyAsync(() -> {
            try { return Settings.load(path); }
            catch (IOException e) { throw new CompletionException(e); }
        }, io);
    }

    void join(UUID id) { open(id.toString()); }
    void leave(UUID id) {
        Slot slot = slots.get(id.toString());
        if (slot != null) slot.active = false;
    }
    Data world() { return get(WORLD); }
    Data player(UUID id) { return get(id.toString()); }

    private Data get(String key) {
        Slot s = slots.get(key);
        return s == null || !s.active || s.retry != 0 ? null : s.data;
    }

    private void open(String key) {
        Slot old = slots.get(key);
        if (old != null) {
            old.active = true;
            return;
        }
        if (slots.size() >= 2049) {
            NimmEssentials.LOG.error("Travel storage capacity exceeded for {}",key);
            return;
        }
        Slot s = new Slot();
        slots.put(key,s);
        s.read = CompletableFuture.supplyAsync(() -> {
            try { return load(folder.resolve(key+".json"),key); }
            catch (Exception e) { throw new CompletionException(e); }
        },io);
    }

    // One outstanding write per slot. A reconnect reuses its slot until the final write completes.
    void tick(long tick) {
        for (var it = slots.entrySet().iterator(); it.hasNext();) {
            var entry = it.next();
            String key = entry.getKey();
            Slot s = entry.getValue();
            if (s.read != null) {
                if (!s.read.isDone()) continue;
                try { s.data = s.read.join(); }
                catch (CompletionException e) { NimmEssentials.LOG.error("Cannot load travel data for " + key,e); }
                s.read = null;
            }
            if (s.write != null) {
                if (!s.write.isDone()) continue;
                try { s.write.join(); s.retry = 0; }
                catch (CompletionException e) {
                    s.data.dirty = true;
                    s.retry = tick + 200;
                    NimmEssentials.LOG.error("Travel save failed for " + key + ", retaining snapshot for retry",e);
                }
                s.write = null;
            }
            if (s.data != null && s.data.dirty) {
                if (tick >= s.retry) schedule(s,key);
            } else if (!s.active) it.remove();
        }
    }

    private void schedule(Slot s,String key) {
        Snapshot copy = s.data.freeze();
        s.data.dirty = false;
        s.write = CompletableFuture.runAsync(() -> {
            try { save(folder.resolve(key+".json"),key,copy); }
            catch (Exception e) { throw new CompletionException(e); }
        },io);
    }

    @Override public void close() {
        // Shutdown is the sole barrier. Queue the latest copy behind any outstanding save.
        for (var e : slots.entrySet()) {
            Slot s = e.getValue();
            if (s.data != null && (s.data.dirty || s.write != null)) schedule(s,e.getKey());
        }
        io.shutdown();
        for (var e : slots.entrySet()) {
            var write = e.getValue().write;
            if (write != null) {
                try { write.join(); }
                catch (CompletionException failure) {
                    NimmEssentials.LOG.error("FINAL TRAVEL SAVE FAILED for " + e.getKey(),failure);
                }
            }
        }
        io.close();
        slots.clear();
    }

    static void atomic(Path file,String text) throws IOException {
        Files.createDirectories(file.getParent());
        Path tmp = file.resolveSibling(file.getFileName()+".tmp");
        try (FileChannel channel = FileChannel.open(tmp,CREATE,WRITE,TRUNCATE_EXISTING)) {
            var buf = ByteBuffer.wrap(text.getBytes(StandardCharsets.UTF_8));
            while (buf.hasRemaining()) channel.write(buf);
            channel.force(true);
        }
        Files.move(tmp,file,ATOMIC_MOVE,REPLACE_EXISTING);
    }

    private static String hash(String key,String json) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
            .digest((key+"\n"+json).getBytes(StandardCharsets.UTF_8)));
    }

    private static Data decode(String text,String key) throws Exception {
        FileData env = JSON.fromJson(text,FileData.class);
        if (env.schema != 1 || !key.equals(env.owner) || !hash(key,env.json).equals(env.sha256))
            throw new IOException("Invalid schema, owner or checksum");
        return JSON.fromJson(env.json,Snapshot.class).thaw();
    }

    static void save(Path file,String key,Snapshot copy) throws Exception {
        String body = JSON.toJson(copy);
        String next = JSON.toJson(new FileData(1,key,hash(key,body),body));
        Path backup = Path.of(file+".bak");
        if (Files.notExists(file)) {
            if (!Files.notExists(backup)) throw new IOException("Missing primary, refusing to overwrite backup");
            atomic(file,next);
            atomic(backup,next);
        } else {
            String previous = Files.readString(file);
            decode(previous,key);
            if (!previous.equals(next) || Files.notExists(backup)) atomic(backup,previous);
            atomic(file,next);
        }
    }

    static Data load(Path file,String key) throws Exception {
        Path backup = Path.of(file+".bak");
        Path temp = Path.of(file+".tmp");
        if (Files.notExists(file) && Files.notExists(backup) && Files.notExists(temp)) return new Data();
        Exception failure = new IOException("No intact travel data at "+file);
        for (Path path : List.of(file,temp,backup)) {
            if (Files.notExists(path)) continue;
            String text;
            Data data;
            try {
                text = Files.readString(path);
                data = decode(text,key);
            }
            catch (Exception ex) { failure.addSuppressed(ex); continue; }
            if (!path.equals(file)) {
                if (Files.exists(file)) Files.copy(file,Path.of(file+".corrupt-"+UUID.randomUUID()));
                if (path.equals(temp)) Files.move(temp,file,ATOMIC_MOVE,REPLACE_EXISTING);
                else atomic(file,text);
                NimmEssentials.LOG.warn("Restored {} from {}",file,path);
            }
            return data;
        }
        throw failure;
    }
}
