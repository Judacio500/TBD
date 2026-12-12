package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;

/** C02 graphical child. No network, JavaFX or game rules. Poll inputs from a launcher worker. */
public final class ViewProcess implements AutoCloseable
{
    private static final int MAX_QUEUE = 1024;
    private static final long MAX_BYTES = 16L * 1024 * 1024;
    private static final long STALL = TimeUnit.SECONDS.toNanos(5);
    private enum State { STARTING, RUNNING, CLOSING, EXITED, CLOSED, FAILED }
    public record Input(InputMode mode, ObjectNode controls)
    {
        public Input { Objects.requireNonNull(mode); controls = controls.deepCopy(); }
        @Override public ObjectNode controls() { return controls.deepCopy(); }
    }
    private record QueuedInput(Input input, int bytes) {}
    private final Process child;
    private final UUID roomId;
    private final Object lock = new Object();
    private final Object stderrLock = new Object();
    private final ArrayDeque<byte[]> reliable = new ArrayDeque<>();
    private final ArrayDeque<QueuedInput> inputs = new ArrayDeque<>();
    private final CompletableFuture<Void> ready = new CompletableFuture<>();
    private final CompletableFuture<Void> bye = new CompletableFuture<>();
    private final String initId = UUID.randomUUID().toString(), stopId = UUID.randomUUID().toString();
    private final byte[] stderr = new byte[8192];
    private int stderrNext, stderrCount;
    private long outBytes, inputBytes, seq, tick, writeStarted;
    private byte[] pendingSnapshot;
    private Input latestState;
    private volatile State state = State.STARTING;
    private volatile EngineException failure;
    private volatile boolean voluntaryExit;
    private volatile boolean byeReceived;

    private ViewProcess(Process child, ViewConfig config)
    {
        this.child = child;
        roomId = config.snapshot().roomId();
        seq = config.snapshot().seq();
        tick = config.snapshot().tick();
    }

    /** Use the verified C06 executable and package root; never pass a shell command. */
    public static ViewProcess start(Path executable, Path directory, ViewConfig config)
    {
        return start(List.of(executable.toAbsolutePath().normalize().toString()), directory, config);
    }

    public static ViewProcess start(List<String> command, Path directory, ViewConfig config)
    {
        Objects.requireNonNull(config);
        // Check size and validity before creating a process.
        JsonSupport.encode(envelope("init_view", "00000000-0000-0000-0000-000000000000", config.payload()));
        ViewProcess view = null;
        try
        {
            ProcessBuilder builder = new ProcessBuilder(List.copyOf(command));
            if(directory != null) builder.directory(directory.toFile());
            view = new ViewProcess(builder.start(), config);
            view.enqueue(JsonSupport.encode(envelope("init_view", view.initId, config.payload())));
            view.worker("view-stdout", view::readLoop);
            view.worker("view-stderr", view::stderrLoop);
            view.worker("view-stdin", view::writeLoop);
            view.worker("view-watchdog", view::watchLoop);
            view.ready.get(10, TimeUnit.SECONDS);
            if(!view.isRunning() && !view.voluntaryExit) throw new IllegalStateException("View stopped during initialization");
            return view;
        }
        catch(InterruptedException e)
        {
            Thread.currentThread().interrupt();
            if(view != null) view.fail("View launch interrupted", e);
            throw new EngineException("ENGINE_FAILED", "View launch interrupted", e);
        }
        catch(IOException | ExecutionException | TimeoutException | RuntimeException e)
        {
            if(view != null) view.fail("View initialization failed", e);
            throw new EngineException("ENGINE_FAILED", "View initialization failed", e);
        }
    }

    private static ObjectNode envelope(String type, String id, ObjectNode payload)
    {
        ObjectNode m = JsonSupport.object();
        m.put("version", 1);
        m.put("type", type);
        if(id != null) m.put("id", id);
        m.set("payload", payload.deepCopy());
        return m;
    }

    private void worker(String name, Runnable task)
    {
        Thread t = new Thread(task, name + "-" + child.pid());
        t.setDaemon(true);
        t.start();
    }

    public UUID roomId() { return roomId; }
    public boolean isRunning() { return state == State.RUNNING; }
    public boolean hasFailed() { return state == State.FAILED; }
    public boolean exitedVoluntarily() { return voluntaryExit; }
    public Optional<EngineException> failure() { return Optional.ofNullable(failure); }
    public boolean isAlive() { return child.isAlive(); }

    /** Returns false for a stale snapshot or a stopped view; invalid data throws. */
    public boolean publishSnapshot(JsonNode payload)
    {
        Snapshot next = new Snapshot(payload, roomId);
        synchronized(lock)
        {
            if(state != State.RUNNING || next.seq() <= seq) return false;
            if(next.tick() < tick) throw new IllegalArgumentException("Snapshot tick regressed");
            pendingSnapshot = JsonSupport.encode(envelope("snapshot", null, next.toJson()));
            seq = next.seq();
            tick = next.tick();
            lock.notifyAll();
            return true;
        }
    }

    /** Accept only validated public events for this room from the network layer. */
    public boolean publishEvent(String type, JsonNode payload)
    {
        if(!Set.of("game_event", "game_over").contains(type)) throw new IllegalArgumentException("Unsupported view event");
        ObjectNode p = JsonSupport.requireObject(payload, "event").deepCopy();
        if(p.has("room_id") && !roomId.equals(JsonSupport.uuid(p, "room_id"))) throw new IllegalArgumentException("Wrong room");
        if(type.equals("game_event") && p.has("public") && !JsonSupport.bool(p,"public")) throw new IllegalArgumentException("Private event");
        p.remove("room_id");
        byte[] bytes = JsonSupport.encode(envelope(type, null, p));
        synchronized(lock)
        {
            if(state != State.RUNNING) return false;
            enqueue(bytes);
            return true;
        }
    }

    /** Reliable discrete input FIFO, independent of replaceable absolute state. */
    public Input pollEvent()
    {
        synchronized(lock)
        {
            QueuedInput q = inputs.pollFirst();
            if(q == null) return null;
            inputBytes -= q.bytes();
            return q.input();
        }
    }

    /** Most recent absolute controls, consumed once; null if unchanged. */
    public Input pollState()
    {
        synchronized(lock)
        {
            Input v = latestState;
            latestState = null;
            return v;
        }
    }

    private void enqueue(byte[] bytes)
    {
        synchronized(lock)
        {
            if(reliable.size() >= MAX_QUEUE || outBytes + bytes.length > MAX_BYTES)
            {
                fail("View output queue exhausted", null);
                throw failure;
            }
            reliable.addLast(bytes);
            outBytes += bytes.length;
            lock.notifyAll();
        }
    }

    private boolean terminal()
    {
        return state == State.EXITED || state == State.CLOSED || state == State.FAILED;
    }

    private void writeLoop()
    {
        try(OutputStream out = new BufferedOutputStream(child.getOutputStream()))
        {
            while(true)
            {
                byte[] bytes;
                synchronized(lock)
                {
                    while(!terminal() && reliable.isEmpty() && pendingSnapshot == null) lock.wait();
                    if(terminal()) return;
                    bytes = reliable.pollFirst();
                    if(bytes != null) outBytes -= bytes.length;
                    else { bytes = pendingSnapshot; pendingSnapshot = null; }
                    writeStarted = System.nanoTime();
                }
                Ndjson.write(out, bytes);
                synchronized(lock) { writeStarted = 0; }
            }
        }
        catch(IOException | InterruptedException | RuntimeException e)
        {
            if(!terminal() && !byeReceived && !voluntaryExit) fail("View pipe write failed", e);
        }
    }

    private void readLoop()
    {
        try(InputStream in = new BufferedInputStream(child.getInputStream()))
        {
            String line;
            while((line = Ndjson.read(in)) != null)
            {
                ObjectNode m = JsonSupport.parseObject(line);
                JsonSupport.integer(m, "version", 1, 1);
                String type = JsonSupport.text(m, "type");
                ObjectNode p = JsonSupport.requireObject(m.get("payload"), "payload");
                synchronized(lock)
                {
                    if(terminal()) return;
                    switch(type)
                    {
                        case "view_ready" ->
                        {
                            if(state != State.STARTING || !initId.equals(JsonSupport.text(m,"id")) || !p.isEmpty()) throw new IOException("Unexpected view_ready");
                            state = State.RUNNING;
                            ready.complete(null);
                        }
                        case "input" ->
                        {
                            if(m.has("id") || (state != State.RUNNING && state != State.CLOSING)) throw new IOException("Unexpected input");
                            String mode = JsonSupport.text(p,"mode");
                            ObjectNode controls = JsonSupport.requireObject(p.get("controls"), "controls");
                            InputMode parsed = switch(mode) { case "state" -> InputMode.STATE; case "event" -> InputMode.EVENT; default -> throw new IOException("Unknown input mode"); };
                            if(state == State.CLOSING) continue;
                            Input input = new Input(parsed, controls);
                            if(parsed == InputMode.STATE) latestState = input;
                            else
                            {
                                int size = line.getBytes(StandardCharsets.UTF_8).length;
                                if(inputs.size() >= MAX_QUEUE || inputBytes + size > MAX_BYTES) throw new IOException("View input queue exhausted");
                                inputs.addLast(new QueuedInput(input,size));
                                inputBytes += size;
                            }
                        }
                        case "view_exit" ->
                        {
                            if(m.has("id") || !p.isEmpty() || state == State.STARTING) throw new IOException("Unexpected view_exit");
                            voluntaryExit = true;
                            state = State.EXITED;
                            bye.complete(null);
                            lock.notifyAll();
                            return;
                        }
                        case "bye" ->
                        {
                            if(state != State.CLOSING || !stopId.equals(JsonSupport.text(m,"id")) || !p.isEmpty()) throw new IOException("Unexpected bye");
                            byeReceived = true;
                            bye.complete(null);
                            return;
                        }
                        case "error" -> throw new IOException("Graphical process reported an error");
                        default -> throw new IOException("Unsupported view frame");
                    }
                }
            }
            if(!terminal() && !byeReceived) fail("View stdout closed unexpectedly", null);
        }
        catch(IOException | RuntimeException e)
        {
            if(!terminal() && !byeReceived) fail("View pipe read failed", e);
        }
    }

    private void stderrLoop()
    {
        try(InputStream in = child.getErrorStream())
        {
            byte[] buf = new byte[1024];
            int n;
            while((n = in.read(buf)) != -1)
            {
                synchronized(stderrLock)
                {
                    for(int i=0;i<n;i++) { stderr[stderrNext] = buf[i]; stderrNext = (stderrNext+1)%stderr.length; }
                    stderrCount = Math.min(stderr.length, stderrCount+n);
                }
            }
        }
        catch(IOException ignored) { }
    }

    public String getStderrTail()
    {
        synchronized(stderrLock)
        {
            byte[] copy = new byte[stderrCount];
            int start = (stderrNext-stderrCount+stderr.length)%stderr.length;
            for(int i=0;i<copy.length;i++) copy[i] = stderr[(start+i)%stderr.length];
            return new String(copy,StandardCharsets.UTF_8);
        }
    }

    private void watchLoop()
    {
        try
        {
            while(!terminal() && !byeReceived)
            {
                synchronized(lock)
                {
                    if(writeStarted != 0 && System.nanoTime()-writeStarted >= STALL)
                    { fail("View pipe stalled",null); return; }
                }
                Thread.sleep(50);
            }
            if(voluntaryExit && (!child.waitFor(3,TimeUnit.SECONDS) || child.exitValue() != 0))
            { fail("View did not exit cleanly",null); }
        }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    private void fail(String message, Throwable cause)
    {
        synchronized(lock)
        {
            if(state == State.FAILED || state == State.CLOSED) return;
            failure = cause == null ? new EngineException("ENGINE_FAILED",message,true) : new EngineException("ENGINE_FAILED",message,cause);
            state = State.FAILED;
            ready.completeExceptionally(failure);
            bye.completeExceptionally(failure);
            reliable.clear(); pendingSnapshot = null; outBytes = 0;
            lock.notifyAll();
        }
        child.destroyForcibly();
    }

    /** Call from a worker, not JavaFX or pipe threads. Total graceful budget is 3s. */
    @Override public synchronized void close()
    {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        try
        {
            synchronized(lock)
            {
                if(state == State.CLOSED || state == State.FAILED) return;
                if(state == State.RUNNING)
                {
                    state = State.CLOSING;
                    pendingSnapshot = null;
                    enqueue(JsonSupport.encode(envelope("shutdown",stopId,JsonSupport.object())));
                }
            }
            bye.get(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS);
            if(!child.waitFor(Math.max(1,deadline-System.nanoTime()),TimeUnit.NANOSECONDS) || child.exitValue() != 0)
                throw new IOException("View did not exit cleanly");
            synchronized(lock)
            {
                if(state != State.FAILED) state = State.CLOSED;
                lock.notifyAll();
            }
        }
        catch(InterruptedException e) { Thread.currentThread().interrupt(); fail("View close interrupted",e); }
        catch(IOException | ExecutionException | TimeoutException | RuntimeException e) { fail("View close failed",e); }
    }
}
