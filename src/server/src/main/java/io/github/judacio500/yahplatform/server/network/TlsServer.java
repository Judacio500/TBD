package io.github.judacio500.yahplatform.server.network;

import io.github.judacio500.yahplatform.server.config.ServerConfig;
import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;

import java.net.*;
import java.io.*;
import java.util.Set;
import java.util.concurrent.*;
import javax.net.ssl.*;
import java.util.HashMap;
import java.util.Map;

public final class TlsServer
{
    private final ServerConfig config;
    private final SSLContext sslContext;
    private final ControlDispatcher dispatcher;
    private final ExecutorService connections;
    private final ExecutorService writers;
    private final Semaphore slots;
    private final Set<SSLSocket> clients = ConcurrentHashMap.newKeySet();
    private volatile SSLServerSocket listener;
    private volatile boolean running;
    private record AuthWindow(long started, int count) {}
    private final Map<InetAddress, AuthWindow> authAttempts = new HashMap<>();

    public TlsServer(ServerConfig config, SSLContext sslContext, ControlDispatcher dispatcher, ExecutorService connections, ExecutorService writers)
    {
        this.config = config;
        this.sslContext = sslContext;
        this.dispatcher = dispatcher;
        this.connections = connections;
        this.writers = writers;
        this.slots = new Semaphore(config.maxConnections());
    }

    public synchronized void start() throws IOException
    {
        if(running || listener != null) throw new IllegalStateException("Listener already started");
        SSLServerSocket server = (SSLServerSocket)sslContext.getServerSocketFactory().createServerSocket();
        try
        {
            server.setReuseAddress(true);
            server.setEnabledProtocols(new String[]{"TLSv1.3"});
            server.setNeedClientAuth(false);
            server.bind(new InetSocketAddress(config.tlsPort()));
            listener = server;
            running = true;
        }
        catch(IOException | RuntimeException e)
        {
            server.close();
            throw e;
        }
    }

    public void acceptLoop()
    {
        while(running)
        {
            try
            {
                SSLSocket socket = (SSLSocket)listener.accept();
                synchronized(this)
                {
                    if(!running || !slots.tryAcquire())
                    {
                        StreamSupport.close(socket);
                        continue;
                    }
                    clients.add(socket);
                    try
                    {
                        connections.execute(() ->
                        {
                            try { handle(socket); }
                            finally
                            {
                                StreamSupport.close(socket);
                                clients.remove(socket);
                                slots.release();
                            }
                        });
                    }
                    catch(RejectedExecutionException e)
                    {
                        clients.remove(socket);
                        slots.release();
                        StreamSupport.close(socket);
                    }
                }
            }
            catch(IOException e)
            {
                if(running) System.err.println("[TLS] Accept failed");
                break;
            }
        }
        close();
    }

    public void handle(SSLSocket socket)
    {
        ConnectionWriter writer = new ConnectionWriter(socket, error -> StreamSupport.close(socket));
        Future<?> task = null;
        ConnectionContext context = new ConnectionContext(socket, writer, true);
        boolean drain = false;
        try
        {
            socket.setTcpNoDelay(true);
            socket.setUseClientMode(false);
            socket.setEnabledProtocols(new String[]{"TLSv1.3"});
            socket.setSoTimeout(5000);
            // SO_TIMEOUT applies per read; watchdog also bounds the whole handshake.
            Thread handshakeDeadline = Thread.startVirtualThread(() ->
            {
                try { Thread.sleep(5000); StreamSupport.close(socket); }
                catch(InterruptedException ignored) {}
            });
            try { socket.startHandshake(); }
            finally { handshakeDeadline.interrupt(); }
            socket.setSoTimeout(15000);
            task = writers.submit(writer);
            InputStream in = new BufferedInputStream(socket.getInputStream());
            while(running && !socket.isClosed())
            {
                ProtocolMessage request = null;
                try
                {
                    String frame = StreamSupport.readFrame(in, 15000);
                    if(frame == null) break;
                    request = ProtocolCodec.decodeRequest(frame);
                    if(context.closing) break;
                    if(("login".equals(request.type()) || "register".equals(request.type())) && !allowAuth(socket.getInetAddress()))
                    {
                        throw new ProtocolException("FORBIDDEN", request.id(), "Authentication rate limit", true);
                    }
                    dispatcher.dispatch(context, request);
                    context.lastValidTraffic = System.nanoTime();
                    if(context.closing)
                    {
                        drain = true;
                        break;
                    }
                }
                catch(Ndjson.FrameException e)
                {
                    StreamSupport.error(writer, null, e.code, e.getMessage(), true);
                    drain = true;
                    break;
                }
                catch(RuntimeException e)
                {
                    if(!StreamSupport.error(writer, request, e))
                    {
                        drain = true;
                        break;
                    }
                }
            }
        }
        catch(SocketTimeoutException e)
        {
            if(task != null && !socket.isClosed())
            {
                StreamSupport.error(writer, null, "TIMEOUT", "Connection idle or frame deadline exceeded", true);
                drain = true;
            }
        }
        catch(IOException | RejectedExecutionException ignored) {}
        finally
        {
            try
            {
                dispatcher.disconnect(context);
            }
            catch(RuntimeException e)
            {
                System.err.println("[TLS] Session cleanup failure: " + e.getClass().getSimpleName());
            }
            if(drain) StreamSupport.drain(writer, task);
            else writer.close();
        }
    }

    private synchronized boolean allowAuth(InetAddress ip)
    {
        long now = System.nanoTime();
        long minute = TimeUnit.MINUTES.toNanos(1);
        AuthWindow window = authAttempts.get(ip);
        if(window == null || now - window.started() >= minute)
        {
            authAttempts.entrySet().removeIf(entry -> now - entry.getValue().started() >= minute);
            if(authAttempts.size() >= 4096) return false;
            authAttempts.put(ip, new AuthWindow(now, 1));
            return true;
        }
        if(window.count() >= 12) return false;
        authAttempts.put(ip, new AuthWindow(window.started(), window.count() + 1));
        return true;
    }

    public synchronized void close()
    {
        running = false;
        if(listener != null)
        {
            try { listener.close(); }
            catch(IOException ignored) {}
        }
        for(SSLSocket socket : clients) StreamSupport.close(socket);
    }
}
