package io.github.judacio500.yahplatform.server.network;

import io.github.judacio500.yahplatform.server.config.ServerConfig;
import io.github.judacio500.yahplatform.server.protocol.*;
import java.net.*;
import java.io.*;
import java.util.Set;
import java.util.concurrent.*;

public final class TcpServer
{
    private final ServerConfig config;
    private final PublicDispatcher dispatcher;
    private final ExecutorService connections;
    private final ExecutorService writers;
    private final Semaphore slots;
    private final Set<Socket> clients = ConcurrentHashMap.newKeySet();
    private volatile ServerSocket listener;
    private volatile boolean running;

    public TcpServer(ServerConfig config, PublicDispatcher dispatcher, ExecutorService connections, ExecutorService writers)
    {
        this.config = config;
        this.dispatcher = dispatcher;
        this.connections = connections;
        this.writers = writers;
        this.slots = new Semaphore(config.maxConnections());
    }

    public synchronized void start() throws IOException
    {
        if(running || listener != null) throw new IllegalStateException("Listener already started");
        ServerSocket server = new ServerSocket();
        try
        {
            server.setReuseAddress(true);
            server.bind(new InetSocketAddress(config.tcpPort()));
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
                Socket socket = (Socket)listener.accept();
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
                if(running) System.err.println("[TCP] Accept failed");
                break;
            }
        }
        close();
    }

    public void handle(Socket socket)
    {
        ConnectionWriter writer = new ConnectionWriter(socket, error -> StreamSupport.close(socket));
        Future<?> task = null;
        boolean drain = false;
        try
        {
            socket.setTcpNoDelay(true);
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
                    if(!writer.send(dispatcher.dispatch(request))) break;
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
            if(drain) StreamSupport.drain(writer, task);
            else writer.close();
        }
    }

    public synchronized void close()
    {
        running = false;
        if(listener != null)
        {
            try { listener.close(); }
            catch(IOException ignored) {}
        }
        for(Socket socket : clients) StreamSupport.close(socket);
    }
}
