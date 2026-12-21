package com.yori3o.yo_hooks.telemetry;

import com.google.gson.Gson;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.time.*;
import java.security.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;
import static java.nio.file.StandardCopyOption.*;
import static java.nio.file.StandardOpenOption.*;

public final class ModTelemetry {
    private static final Gson JSON = new Gson();
    private static final URI API = URI.create("https://yori3o.com/api/mod-telemetry/v1/");
    private static final class Transport {
        static final HttpClient HTTP = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(2)).build();
    }
    private record Credentials(String sender_uuid, String delete_secret) {}
    private record Start(String sender_uuid, String session_uuid, long started_at, String delete_hash,
        String minecraft_version, String mod_loader, String loader_version,
        Set<String> installed_mods, Map<String,String> mod_versions,
        String game_language) {}
    private record End(String sender_uuid, String session_uuid, long started_at, String delete_hash,
        long duration_seconds, long world_seconds) {}
    private record Pending(Start start, End end) {}

    private final ScheduledExecutorService io = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "yori3o-telemetry");
        t.setDaemon(true);
        return t;
    });
    private final Path dir, file;
    private final Start start;
    private final FileChannel lock;
    private final long launch = System.nanoTime();
    private long worldStart, accumulated;
    private boolean inWorld;
    private volatile boolean finished;
    private volatile boolean disabled;

    private static Path directory(Path config) { return config.resolve("yori3o-telemetry"); }
    private static Path pending(Path dir) { return dir.resolve("delete.json"); }
    private static Path identity(Path dir) { return dir.resolve("identity.json"); }
    private static String encode(byte[] bytes) {
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private static Credentials readCredentials(Path path) throws IOException {
        Credentials c = JSON.fromJson(Files.readString(path), Credentials.class);
        if (c == null || c.sender_uuid() == null || c.delete_secret() == null)
            throw new IOException("Missing telemetry credentials");
        UUID id = UUID.fromString(c.sender_uuid());
        byte[] key = Base64.getUrlDecoder().decode(c.delete_secret());
        if (id.version()!=4 || id.variant()!=2 || key.length!=32 || !encode(key).equals(c.delete_secret()))
            throw new IOException("Invalid telemetry credentials");
        return c;
    }

    private static String verifier(Credentials c) {
        try {
            return encode(MessageDigest.getInstance("SHA-256")
                .digest(c.delete_secret().getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }

    public static boolean deletionPending(Path config) {
        return Files.exists(pending(directory(config)));
    }

    // Сначала сохрани false в настройках и вызови disable() активного отправителя.
    // true означает очередь, подтверждение определяется через deletionPending().
    public static boolean requestDeletion(Path config) throws IOException {
        Path dir = directory(config);
        if (Files.notExists(dir)) return false;
        if (!deletionPending(config)) {
            try (FileChannel owner = FileChannel.open(dir.resolve("owner.lock"), CREATE, WRITE);
                 FileLock held = owner.tryLock()) {
                if (held == null) throw new IOException("Telemetry busy");
                if (Files.notExists(identity(dir))) return false;
                readCredentials(identity(dir));
                Files.move(identity(dir), pending(dir), ATOMIC_MOVE);
            }
        }
        resumeDeletion(dir);
        return true;
    }

    private static void resumeDeletion(Path dir) throws IOException {
        FileChannel owner = FileChannel.open(dir.resolve("owner.lock"), CREATE, WRITE);
        try {
            if (owner.tryLock() == null) { owner.close(); return; }
            if (Files.notExists(pending(dir))) { owner.close(); return; }
            Credentials c = readCredentials(pending(dir));
            ScheduledExecutorService worker = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread thread = new Thread(r,"yori3o-delete");
                thread.setDaemon(true);
                return thread;
            });
            worker.execute(new Runnable() {
                long delay = 5;
                public void run() {
                    // A locked local checkpoint must not prevent server-side deletion.
                    try { clearSessions(dir); } catch (IOException ignored) {}
                    try {
                        int status = send("delete", c);
                        if (status == 204) {
                            Files.deleteIfExists(pending(dir));
                            worker.shutdown();
                            try { owner.close(); } catch (IOException ignored) {}
                            return;
                        }
                        if (status == 429) delay = Math.max(delay,60);
                        if (status == 400 || status == 403)
                            System.err.println("Telemetry deletion could not be verified. HTTP " + status);
                    } catch (IOException ignored) {}
                    worker.schedule(this, delay, TimeUnit.SECONDS);
                    delay = Math.min(3600, delay * 2);
                }
            });
        } catch (OverlappingFileLockException busy) {
            owner.close(); // Другая задача уже отправляет запрос удаления.
        } catch (IOException | RuntimeException e) {
            owner.close();
            throw e;
        }
    }

    // Вызывать из одного общего клиентского модуля после загрузки настроек.
    public static ModTelemetry open(boolean enabled, Path config, String mc, String loader,
            String loaderVersion, Map<String,String> ownMods, String language) {
        Path dir = directory(config);
        FileChannel channel = null;
        try {
            if (deletionPending(config)) { resumeDeletion(dir); return null; }
            if (!enabled && Files.notExists(dir)) return null;
            Files.createDirectories(dir);
            channel = FileChannel.open(dir.resolve("owner.lock"), CREATE, WRITE);
            if (channel.tryLock() == null) { channel.close(); return null; }
            if (deletionPending(config)) { channel.close(); resumeDeletion(dir); return null; }
            if (!enabled) { clearSessions(dir); channel.close(); return null; }
            Path id = identity(dir);
            if (Files.notExists(id)) {
                byte[] key = new byte[32];
                new SecureRandom().nextBytes(key);
                Credentials fresh = new Credentials(UUID.randomUUID().toString(), encode(key));
                Path tmp = dir.resolve("identity.tmp");
                Files.writeString(tmp, JSON.toJson(fresh));
                Files.move(tmp, id, ATOMIC_MOVE);
            }
            Credentials credentials = readCredentials(id);
            Map<String,String> mods = Map.copyOf(ownMods);
            Start s = new Start(credentials.sender_uuid(), UUID.randomUUID().toString(),
                Instant.now().getEpochSecond(), verifier(credentials), mc, loader, loaderVersion, mods.keySet(),
                mods, language);
            return new ModTelemetry(dir, channel, s);
        } catch (IOException | RuntimeException e) {
            if (channel != null) try { channel.close(); } catch (IOException ignored) {}
            return null;
        }
    }

    private ModTelemetry(Path dir, FileChannel lock, Start start) throws IOException {
        this.dir=dir; this.lock=lock; this.start=start;
        file=dir.resolve(start.session_uuid()+".json");
        write(snapshot());
        io.execute(() -> { post("start", start); retryOld(); });
        io.scheduleWithFixedDelay(() -> {
            try { checkpoint(); } catch (IOException ignored) {}
        }, 60, 60, TimeUnit.SECONDS);
    }

    // На каждом клиентском тике передать наличие загруженного мира.
    public synchronized void world(boolean present) {
        if (inWorld == present || finished || disabled) return;
        long now=System.nanoTime();
        if (present) worldStart=now;
        else accumulated+=now-worldStart;
        inWorld=present;
    }

    private synchronized Pending snapshot() {
        long now=System.nanoTime();
        long total=Math.min(604800, TimeUnit.NANOSECONDS.toSeconds(now-launch));
        long world=TimeUnit.NANOSECONDS.toSeconds(accumulated+(inWorld ? now-worldStart : 0));
        return new Pending(start,new End(start.sender_uuid(),start.session_uuid(),start.started_at(),start.delete_hash(),total,Math.min(world,total)));
    }

    private synchronized void checkpoint() throws IOException {
        if (!finished && !disabled) write(snapshot());
    }

    private synchronized void write(Pending p) throws IOException {
        if (disabled) return;
        Path tmp=dir.resolve("checkpoint.tmp");
        Files.writeString(tmp, JSON.toJson(p));
        Files.move(tmp, file, ATOMIC_MOVE, REPLACE_EXISTING);
    }

    private int post(String route,Object payload) {
        return disabled || Thread.currentThread().isInterrupted() ? 0 : send(route,payload);
    }

    private static int send(String route,Object payload) {
        try {
            HttpRequest req=HttpRequest.newBuilder(API.resolve(route))
                .header("Content-Type","application/json").timeout(Duration.ofSeconds(3))
                .POST(HttpRequest.BodyPublishers.ofString(JSON.toJson(payload))).build();
            return Transport.HTTP.send(req,HttpResponse.BodyHandlers.discarding()).statusCode();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (IOException | RuntimeException ignored) {}
        return 0;
    }

    private boolean deliver(Path path, Pending p) throws IOException {
        int status=post("start",p.start());
        if (status==204) status=post("end",p.end());
        if (status!=204 && status!=400 && status!=413 && status!=415 && status!=410) return false;
        Files.deleteIfExists(path);
        return true;
    }

    private void retryOld() {
        try (DirectoryStream<Path> files=Files.newDirectoryStream(dir,"????????-????-????-????-????????????.json")) {
            int budget=8;
            for (Path path:files) {
                if (disabled || budget==0 || finished) return;
                if (file.equals(path)) continue;
                try {
                    if (Files.size(path)>16384) { Files.deleteIfExists(path); continue; }
                    Pending p=JSON.fromJson(Files.readString(path),Pending.class);
                    if (p==null || p.start()==null || p.end()==null ||
                        !start.sender_uuid().equals(p.start().sender_uuid()) ||
                        !start.sender_uuid().equals(p.end().sender_uuid()) ||
                        !start.delete_hash().equals(p.start().delete_hash()) ||
                        !start.delete_hash().equals(p.end().delete_hash()) ||
                        !Objects.equals(p.start().session_uuid(),p.end().session_uuid()) ||
                        Instant.now().getEpochSecond()-p.start().started_at()>604800) {
                        Files.deleteIfExists(path); continue;
                    }
                    budget--;
                    if (!deliver(path,p)) return;
                } catch (com.google.gson.JsonParseException e) { Files.deleteIfExists(path); }
            }
        } catch (IOException ignored) {}
    }

    // Только при нормальном закрытии игры.
    public void finish() {
        Pending last;
        synchronized(this) {
            if (finished || disabled) return;
            finished=true;
            last=snapshot();
            try { write(last); } catch (IOException ignored) {}
        }
        io.execute(() -> {
            try { deliver(file,last); } catch (IOException ignored) {}
            finally { release(); }
        });
        io.shutdown();
        try { io.awaitTermination(1500,TimeUnit.MILLISECONDS); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    public synchronized void disable() {
        disabled=true;
        io.shutdownNow();
        try { clearSessions(dir); } catch (IOException ignored) {}
        release();
    }

    private void release() {
        try { lock.close(); } catch (IOException ignored) {}
    }

    private static void clearSessions(Path dir) throws IOException {
        if (!Files.isDirectory(dir)) return;
        Files.deleteIfExists(dir.resolve("checkpoint.tmp"));
        try (DirectoryStream<Path> files=Files.newDirectoryStream(dir,"????????-????-????-????-????????????.json")) {
            for (Path path:files) Files.deleteIfExists(path);
        }
    }
}
