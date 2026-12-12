package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;

/* 1. Start   -> Launch one C process per room; wait for ready.
 * 2. Send    -> Enqueue complete frames; only the writer touches stdin.
 * 3. Receive -> Read stdout independently; correlate replies and cache snapshots.
 * 4. Notify  -> Deliver reliable events separately from pipe I/O.
 * 5. Stop    -> Await bye and process exit; force termination on failure.
 *
 * The server supplies an authenticated playerId. Controls remain game-defined.
 * No sockets, database, simulation or user-session logic belongs in this class.
 */
public final class RoomEngine implements AutoCloseable
{
    private static final int MAX_QUEUE = 1024;
    private static final long MAX_QUEUE_BYTES = 16L * 1024 * 1024;
    private static final long STALL_NS = TimeUnit.SECONDS.toNanos(5);
    private enum State { STARTING, RUNNING, CLOSING, CLOSED, FAILED }
    private record Pending(String expected, UUID player, CompletableFuture<ObjectNode> reply) {}
    private record Notice(String type, ObjectNode payload, EngineException error, int bytes) {}

    private final UUID roomId;
    private final Process process;
    private final RoomListener listener;
    private final Object outLock = new Object();
    private final Object noticeLock = new Object();
    private final Object lifecycle = new Object();
    private final Object stderrLock = new Object();
    private final byte[] stderrTail = new byte[8192];
    private int stderrCount;
    private int stderrNext;
    private final ArrayDeque<byte[]> outgoing = new ArrayDeque<>();
    private final ArrayDeque<Notice> notices = new ArrayDeque<>();
    private final ConcurrentMap<String, Pending> pending = new ConcurrentHashMap<>();
    private final AtomicReference<Snapshot> latest = new AtomicReference<>();
    private final AtomicReference<EngineException> failure = new AtomicReference<>();
    private volatile State state = State.STARTING;
    private volatile long writeStarted;
    private volatile boolean byeReceived;
    private volatile Snapshot initial;
    private long outBytes, noticeBytes;
    private Snapshot noticeSnapshot;
    private boolean overReceived;

    private RoomEngine(Process process, UUID roomId, RoomListener listener)
    {
        this.process = process;
        this.roomId = roomId;
        this.listener = listener;
    }

    public static RoomEngine start(Path executable, RoomConfig config, RoomListener listener)
    {
        Path absolute = executable.toAbsolutePath().normalize();
        return start(List.of(absolute.toString()), absolute.getParent(), config, listener);
    }

    /** Explicit argv, never a shell command. Directory can contain game assets. */
    public static RoomEngine start(List<String> command, Path directory, RoomConfig config, RoomListener listener)
    {
        return start(command, directory, config, listener, engine -> {});
    }

    /** Register process ownership before initialization; the callback must not block. */
    public static RoomEngine start(List<String> command, Path directory, RoomConfig config, RoomListener listener, java.util.function.Consumer<RoomEngine> onSpawn)
    {
        Objects.requireNonNull(onSpawn);
        Objects.requireNonNull(config);
        Objects.requireNonNull(listener);
        // Validate the outbound init before creating a process.
        JsonSupport.encode(envelope("init", UUID.randomUUID().toString(), config.payload()));
        try
        {
            ProcessBuilder builder = new ProcessBuilder(List.copyOf(command));
            if(directory != null)
            {
                builder.directory(directory.toFile());
            }
            Process child = builder.start();
            RoomEngine room = new RoomEngine(child, config.roomId(), listener);
            try
            {
                onSpawn.accept(room);
                room.launchWorkers();
                room.request("init", "ready", null, config.payload(), 10_000);
                synchronized(room.outLock)
                {
                    if(room.state != State.STARTING)
                    {
                        throw room.unavailable();
                    }
                    room.state = State.RUNNING;
                }
                return room;
            }
            catch(RuntimeException e)
            {
                room.fail(e instanceof EngineException ex && ex.fatal() ? ex :
                    new EngineException("ENGINE_FAILED", "Initialization failed", e));
                throw e;
            }
        }
        catch(IOException e)
        {
            throw new EngineException("ENGINE_FAILED", "Could not launch C process", e);
        }
    }

    public boolean awaitTermination(long timeoutMillis)
    {
        try
        {
            return process.waitFor(timeoutMillis, TimeUnit.MILLISECONDS);
        }
        catch(InterruptedException e)
        {
            Thread.currentThread().interrupt();
            return !process.isAlive();
        }
    }

    public boolean hasFailed()
    {
        return state == State.FAILED;
    }

    public UUID roomId() { return roomId; }
    public long pid() { return process.pid(); }
    public boolean isRunning() { return state == State.RUNNING; }
    public Snapshot getInitialSnapshot() { return initial; }
    public Snapshot getLatestSnapshot() { return latest.get(); }

    /** Bounded diagnostic tail, not protocol output. Do not forward to clients. */
    public String getStderrTail()
    {
        synchronized(stderrLock)
        {
            byte[] copy = new byte[stderrCount];
            int start = (stderrNext - stderrCount + stderrTail.length) % stderrTail.length;
            for(int i = 0; i < stderrCount; i++)
            {
                copy[i] = stderrTail[(start + i) % stderrTail.length];
            }
            return new String(copy, java.nio.charset.StandardCharsets.UTF_8);
        }
    }

    /** Blocks only the calling server task. No tick synchronization required. */
    public Snapshot joinPlayer(UUID playerId)
    {
        Objects.requireNonNull(playerId);
        synchronized(lifecycle)
        {
            requireRunning();
            ObjectNode p = JsonSupport.object();
            p.put("player_id", playerId.toString());
            ObjectNode reply = request("player_join", "player_joined", playerId, p, 10_000);
            return new Snapshot(reply.get("snapshot"), roomId);
        }
    }

    public void leavePlayer(UUID playerId)
    {
        Objects.requireNonNull(playerId);
        synchronized(lifecycle)
        {
            requireRunning();
            ObjectNode p = JsonSupport.object();
            p.put("player_id", playerId.toString());
            request("player_leave", "player_left", playerId, p, 10_000);
        }
    }

    /** Returns true if queued, false if full. Not an acknowledgement of game effect.
     * STATE can be discarded by the server when full; EVENT must report rejection.
     * Caller must supply monotonically increasing seq per player/mode.
     */
    public boolean sendInput(UUID playerId, long inputSeq, InputMode mode, ObjectNode controls)
    {
        Objects.requireNonNull(playerId);
        Objects.requireNonNull(mode);
        Objects.requireNonNull(controls);
        if(inputSeq < 0 || inputSeq > JsonSupport.MAX_SEQ)
        {
            throw new IllegalArgumentException("Invalid input sequence");
        }
        ObjectNode payload = JsonSupport.object();
        payload.put("player_id", playerId.toString());
        payload.put("input_seq", inputSeq);
        payload.put("mode", mode.wire);
        payload.set("controls", controls.deepCopy());
        byte[] bytes = JsonSupport.encode(envelope("input", null, payload));
        synchronized(outLock)
        {
            requireRunning();
            return offerLocked(bytes);
        }
    }

    public void shutdown()
    {
        synchronized(lifecycle)
        {
            synchronized(outLock)
            {
                if(state == State.CLOSED || state == State.FAILED)
                {
                    return;
                }
                requireRunning();
                state = State.CLOSING;
            }
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
            try
            {
                request("shutdown", "bye", null, JsonSupport.object(), 3_000);
                long remaining = Math.max(0, deadline - System.nanoTime());
                if(!process.waitFor(remaining, TimeUnit.NANOSECONDS) || process.exitValue() != 0)
                {
                    throw new EngineException("ENGINE_FAILED", "Child did not exit cleanly", true);
                }
                synchronized(outLock)
                {
                    if(state == State.FAILED)
                    {
                        throw unavailable();
                    }
                    state = State.CLOSED;
                    outLock.notifyAll();
                }
                signalNotices();
            }
            catch(InterruptedException e)
            {
                Thread.currentThread().interrupt();
                EngineException error = new EngineException("ENGINE_FAILED", "Shutdown interrupted", e);
                fail(error);
                throw error;
            }
            catch(RuntimeException e)
            {
                EngineException error = e instanceof EngineException ex && ex.fatal() ? ex :
                    new EngineException("ENGINE_FAILED", "Shutdown failed", e);
                fail(error);
                throw error;
            }
        }
    }

    @Override
    public void close()
    {
        shutdown();
    }

    private void launchWorkers()
    {
        startWorker("notifier", this::notificationLoop);
        startWorker("reader", this::readerLoop);
        startWorker("writer", this::writerLoop);
        startWorker("stderr", this::stderrLoop);
        startWorker("watchdog", this::watchdogLoop);
    }

    private void startWorker(String name, Runnable work)
    {
        // JDK 21 monitor waits and blocking process streams: use dedicated daemon workers.
        Thread.ofPlatform().daemon().name("yah-" + roomId + "-" + name).start(work);
    }

    private static ObjectNode envelope(String type, String id, ObjectNode payload)
    {
        ObjectNode root = JsonSupport.object();
        root.put("version", 1);
        root.put("type", type);
        if(id != null)
        {
            root.put("id", id);
        }
        root.set("payload", payload);
        return root;
    }

    private ObjectNode request(String type, String expected, UUID player, ObjectNode payload,
                               long timeoutMs)
    {
        String id = UUID.randomUUID().toString();
        byte[] bytes = JsonSupport.encode(envelope(type, id, payload));
        Pending item = new Pending(expected, player, new CompletableFuture<>());
        synchronized(outLock)
        {
            boolean allowed = switch(type)
            {
                case "init" -> state == State.STARTING;
                case "shutdown" -> state == State.CLOSING;
                default -> state == State.RUNNING;
            };
            if(!allowed)
            {
                throw unavailable();
            }
            pending.put(id, item);
            if(!offerLocked(bytes))
            {
                pending.remove(id);
                throw new EngineException("QUEUE_FULL", "IPC outbound queue is full", false);
            }
        }
        try
        {
            return item.reply().get(timeoutMs, TimeUnit.MILLISECONDS);
        }
        catch(TimeoutException e)
        {
            EngineException error = new EngineException("TIMEOUT", "Timed out waiting for " + expected, e);
            fail(error); // Never retry a potentially applied mutation blindly.
            throw error;
        }
        catch(InterruptedException e)
        {
            Thread.currentThread().interrupt();
            EngineException error = new EngineException("ENGINE_FAILED", "Request interrupted", e);
            fail(error);
            throw error;
        }
        catch(ExecutionException e)
        {
            if(e.getCause() instanceof EngineException error)
            {
                throw error;
            }
            throw new EngineException("ENGINE_FAILED", "Request failed", e.getCause());
        }
        finally
        {
            pending.remove(id);
        }
    }

    private boolean offerLocked(byte[] bytes)
    {
        if(outgoing.size() >= MAX_QUEUE || outBytes + bytes.length > MAX_QUEUE_BYTES)
        {
            return false;
        }
        outgoing.addLast(bytes);
        outBytes += bytes.length;
        outLock.notifyAll();
        return true;
    }

    private void writerLoop()
    {
        try(OutputStream out = new BufferedOutputStream(process.getOutputStream()))
        {
            while(true)
            {
                byte[] bytes;
                synchronized(outLock)
                {
                    while(outgoing.isEmpty() && !terminal())
                    {
                        outLock.wait();
                    }
                    if(terminal())
                    {
                        return;
                    }
                    bytes = outgoing.removeFirst();
                    outBytes -= bytes.length;
                    writeStarted = System.nanoTime();
                }
                // Potentially blocking write occurs outside all locks.
                Ndjson.write(out, bytes);
                writeStarted = 0;
            }
        }
        catch(IOException | InterruptedException e)
        {
            if(!terminal() && !byeReceived)
            {
                fail(new EngineException("ENGINE_FAILED", "IPC write failed", e));
            }
        }
        finally
        {
            writeStarted = 0;
        }
    }

    private void readerLoop()
    {
        try(InputStream in = new BufferedInputStream(process.getInputStream()))
        {
            String line;
            while((line = Ndjson.read(in)) != null)
            {
                if(terminal())
                {
                    return;
                }
                dispatch(JsonSupport.parseObject(line), line.length() * 4);
            }
            if(!terminal() && !(state == State.CLOSING && byeReceived))
            {
                fail(new EngineException("ENGINE_FAILED", "Unexpected C stdout EOF", true));
            }
        }
        catch(IOException | RuntimeException e)
        {
            if(!terminal())
            {
                fail(new EngineException("ENGINE_FAILED", "Invalid or failed IPC output", e));
            }
        }
    }

    private void dispatch(ObjectNode root, int bytes)
    {
        JsonSupport.integer(root, "version", 1, 1);
        String type = JsonSupport.text(root, "type");
        ObjectNode p = JsonSupport.requireObject(root.get("payload"), "payload");
        String id = root.has("id") ? JsonSupport.text(root, "id") : null;
        if(id != null && (id.length() > 64 || !id.chars().allMatch(c -> c >= 32 && c <= 126)))
        {
            throw new IllegalArgumentException("Invalid response id");
        }
        Pending item = id == null ? null : pending.get(id);
        if(id != null && item == null)
        {
            throw new IllegalArgumentException("Uncorrelated response");
        }
        if(type.equals("error"))
        {
            EngineException error = new EngineException(JsonSupport.text(p, "code"),
                JsonSupport.text(p, "message"), JsonSupport.bool(p, "fatal"));
            if(error.fatal())
            {
                fail(error);
            }
            else if(item != null)
            {
                if(!item.reply().completeExceptionally(error))
                {
                    throw new IllegalArgumentException("Duplicate error response");
                }
            }
            else
            {
                notifyReliable(new Notice("error", null, error, bytes));
            }
            return;
        }
        if(item != null)
        {
            if(!item.expected().equals(type) || item.reply().isDone())
            {
                throw new IllegalArgumentException("Unexpected response type or duplicate response");
            }
            if(item.player() != null && !item.player().equals(JsonSupport.uuid(p, "player_id")))
            {
                throw new IllegalArgumentException("Response player mismatch");
            }
            switch(type)
            {
                case "ready" ->
                {
                    Snapshot snapshot = new Snapshot(p.get("snapshot"), roomId);
                    if(snapshot.seq() != 0 || snapshot.tick() != 0 || initial != null)
                    {
                        throw new IllegalArgumentException("Invalid initial snapshot");
                    }
                    initial = snapshot;
                    cache(snapshot);
                }
                case "player_joined" -> cache(new Snapshot(p.get("snapshot"), roomId));
                case "player_left" -> { /* Identity checked above. */ }
                case "bye" ->
                {
                    if(!p.isEmpty()) throw new IllegalArgumentException("Nonempty bye");
                    byeReceived = true;
                }
                default -> throw new IllegalArgumentException("Unsupported response");
            }
            item.reply().complete(p);
            return;
        }
        if(initial == null || byeReceived)
        {
            throw new IllegalArgumentException("Event outside active IPC lifetime");
        }
        switch(type)
        {
            case "snapshot" -> cache(new Snapshot(p, roomId));
            case "game_event" ->
            {
                JsonSupport.uuid(p, "event_id");
                JsonSupport.integer(p, "tick", 0, JsonSupport.MAX_SEQ);
                JsonSupport.text(p, "name");
                JsonSupport.requireObject(p.get("data"), "event data");
                JsonSupport.bool(p, "public");
                // Persisting/deduplicating event IDs across a match belongs to the server.
                notifyReliable(new Notice(type, p, null, bytes));
            }
            case "game_over" ->
            {
                if(overReceived) throw new IllegalArgumentException("Duplicate game_over");
                JsonSupport.integer(p, "tick", 0, JsonSupport.MAX_SEQ);
                JsonNode results = p.get("results");
                if(results == null || !results.isArray()) throw new IllegalArgumentException("Invalid results");
                Set<UUID> players = new HashSet<>();
                for(JsonNode result : results)
                {
                    JsonSupport.requireObject(result, "result");
                    if(!players.add(JsonSupport.uuid(result, "player_id")))
                    {
                        throw new IllegalArgumentException("Duplicate result player");
                    }
                    JsonSupport.integer(result, "score", Integer.MIN_VALUE, Integer.MAX_VALUE);
                }
                overReceived = true;
                notifyReliable(new Notice(type, p, null, bytes));
            }
            default -> throw new IllegalArgumentException("Unsupported event type: " + type);
        }
    }

    private void cache(Snapshot snapshot)
    {
        // Only reader writes latest. Old snapshots can follow reliable replies.
        Snapshot previous = latest.get();
        if(previous != null && snapshot.seq() <= previous.seq())
        {
            return;
        }
        if(previous != null && snapshot.tick() < previous.tick())
        {
            throw new IllegalArgumentException("Snapshot tick regressed");
        }
        latest.set(snapshot);
        synchronized(noticeLock)
        {
            noticeSnapshot = snapshot;
            noticeLock.notifyAll();
        }
    }

    private void notifyReliable(Notice notice)
    {
        boolean accepted;
        synchronized(noticeLock)
        {
            accepted = notices.size() < MAX_QUEUE && noticeBytes + notice.bytes() <= MAX_QUEUE_BYTES;
            if(accepted)
            {
                notices.addLast(notice);
                noticeBytes += notice.bytes();
                noticeLock.notifyAll();
            }
        }
        if(!accepted)
        {
            fail(new EngineException("ENGINE_FAILED", "Reliable notification backlog exhausted", true));
        }
    }

    private void notificationLoop()
    {
        try
        {
            while(true)
            {
                Notice notice = null;
                Snapshot snapshot = null;
                EngineException terminalError = null;
                synchronized(noticeLock)
                {
                    while(notices.isEmpty() && noticeSnapshot == null && !terminal())
                    {
                        noticeLock.wait();
                    }
                    if(state == State.FAILED)
                    {
                        terminalError = failure.get();
                    }
                    else if(!notices.isEmpty())
                    {
                        notice = notices.removeFirst();
                        noticeBytes -= notice.bytes();
                    }
                    else if(noticeSnapshot != null)
                    {
                        snapshot = noticeSnapshot;
                        noticeSnapshot = null;
                    }
                    else if(terminal())
                    {
                        return;
                    }
                }
                if(terminalError != null)
                {
                    listener.onFailure(terminalError);
                    return;
                }
                if(notice != null)
                {
                    switch(notice.type())
                    {
                        case "game_event" -> listener.onGameEvent(notice.payload());
                        case "game_over" -> listener.onGameOver(notice.payload());
                        case "error" -> listener.onError(notice.error());
                        default -> throw new IllegalStateException("Unknown notice");
                    }
                }
                else if(snapshot != null)
                {
                    listener.onSnapshot(snapshot);
                }
            }
        }
        catch(InterruptedException e)
        {
            fail(new EngineException("ENGINE_FAILED", "Notifier interrupted", e));
        }
        catch(RuntimeException e)
        {
            // A broken server callback is a room failure, not a pipe-reader failure.
            if(!terminal())
            {
                EngineException error = new EngineException("ENGINE_FAILED", "Room callback failed", e);
                fail(error);
                try { listener.onFailure(error); } catch(RuntimeException ignored) { }
            }
        }
    }

    private void stderrLoop()
    {
        // Drain bounded chunks; arbitrary stderr lines cannot allocate unbounded memory.
        try(InputStream in = process.getErrorStream())
        {
            byte[] buffer = new byte[4096];
            int n;
            while((n = in.read(buffer)) != -1)
            {
                synchronized(stderrLock)
                {
                    for(int i = 0; i < n; i++)
                    {
                        stderrTail[stderrNext] = buffer[i];
                        stderrNext = (stderrNext + 1) % stderrTail.length;
                        stderrCount = Math.min(stderrCount + 1, stderrTail.length);
                    }
                }
            }
        }
        catch(IOException ignored) { }
    }

    private void watchdogLoop()
    {
        try
        {
            while(!terminal())
            {
                long started = writeStarted;
                if(started != 0 && System.nanoTime() - started >= STALL_NS)
                {
                    fail(new EngineException("TIMEOUT", "C stdin stalled for five seconds", true));
                    return;
                }
                Thread.sleep(50);
            }
        }
        catch(InterruptedException e)
        {
            fail(new EngineException("ENGINE_FAILED", "IPC watchdog interrupted", e));
        }
    }

    private boolean terminal()
    {
        return state == State.CLOSED || state == State.FAILED;
    }

    private void requireRunning()
    {
        if(state != State.RUNNING)
        {
            throw unavailable();
        }
    }

    private EngineException unavailable()
    {
        EngineException error = failure.get();
        return error != null ? error : new EngineException("ROOM_CONFLICT", "Engine is " + state, false);
    }

    private void signalNotices()
    {
        synchronized(noticeLock)
        {
            noticeLock.notifyAll();
        }
    }

    private void fail(EngineException error)
    {
        synchronized(outLock)
        {
            if(terminal()) return;
            failure.set(error);
            state = State.FAILED;
            outgoing.clear();
            outBytes = 0;
            outLock.notifyAll();
        }
        pending.values().forEach(item -> item.reply().completeExceptionally(error));
        // ProcessHandle does not acquire the blocked stream writer's monitor.
        try
        {
            process.toHandle().destroyForcibly();
        }
        finally
        {
            synchronized(noticeLock)
            {
                notices.clear();
                noticeBytes = 0;
                noticeSnapshot = null;
                noticeLock.notifyAll();
            }
        }
    }
}
