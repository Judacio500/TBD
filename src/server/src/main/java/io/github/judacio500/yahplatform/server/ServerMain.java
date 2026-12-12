package io.github.judacio500.yahplatform.server;

import io.github.judacio500.yahplatform.server.config.*;
import io.github.judacio500.yahplatform.server.network.*;
import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;
import io.github.judacio500.yahplatform.server.room.*;
import io.github.judacio500.yahplatform.server.session.*;
import io.github.judacio500.yahplatform.server.catalog.*;
import io.github.judacio500.yahplatform.server.persistence.*;
import io.github.judacio500.yahplatform.server.security.*;
import javax.net.ssl.SSLContext;
import java.net.*;
import java.nio.file.*;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.*;

public final class ServerMain
{
    private ServerMain() {}

    public static void main(String[] args) throws Exception
    {
        if(args.length == 1 && "--db".equals(args[0]))
        {
            ServerConfig config = ServerConfig.defaults();
            SSLContext tls = TlsContextFactory.create(TlsConfig.fromEnvironment());
            try(DatabaseRepositories database = DatabaseRepositories.fromEnvironment())
            {
                run(config, tls, database.bundle());
            }
            return;
        }
        if(args.length < 1 || !"--dev".equals(args[0]) || args.length > 2)
        {
            throw new IllegalArgumentException("Use --dev [trusted C executable] or --db");
        }
        boolean windows = System.getProperty("os.name").toLowerCase(java.util.Locale.ROOT).contains("win");
        Path executable = Path.of(args.length == 2 ? args[1] : "src/sdk/c/build/yah-sdk" + (windows ? ".exe" : "")).toAbsolutePath().normalize();
        if(!Files.isRegularFile(executable)) throw new IllegalArgumentException("Build the C executable first: " + executable);
        ServerConfig config = ServerConfig.defaults();
        SSLContext tls = TlsContextFactory.create(TlsConfig.fromEnvironment());
        run(config, tls, DevelopmentData.create(executable));
    }

    public static void run(ServerConfig config, SSLContext sslContext, Repositories repositories) throws Exception
    {
        try(DatagramSocket socket = new DatagramSocket(config.udpPort()))
        {
            ExecutorService connections = Executors.newVirtualThreadPerTaskExecutor();
            ExecutorService writers = Executors.newVirtualThreadPerTaskExecutor();
            ExecutorService lifecycle = boundedExecutor("yah-lifecycle", 1024);
            ExecutorService persistence = boundedExecutor("yah-persistence", 1024);
            ScheduledExecutorService scheduler = Executors.newScheduledThreadPool(2);
            CatalogService catalog = new CatalogService(repositories.catalog());
            SessionManager sessions = new SessionManager(repositories.lifecycle());
            AuthService auth = new AuthService(repositories.users(), sessions);
            UdpChannelRegistry channels = new UdpChannelRegistry();
            SnapshotPublisher publisher = new SnapshotPublisher(sessions, channels, socket);
            RoomManager rooms = new RoomManager(config, catalog, repositories, sessions, channels, publisher, lifecycle, persistence);
            PublicDispatcher publicDispatcher = new PublicDispatcher(catalog, rooms);
            ControlDispatcher control = new ControlDispatcher(publicDispatcher, auth, sessions, rooms, catalog, config);
            UdpDispatcher udpDispatcher = new UdpDispatcher(rooms, channels, socket);
            TcpServer tcp = new TcpServer(config, publicDispatcher, connections, writers);
            TlsServer tls = new TlsServer(config, sslContext, control, connections, writers);
            UdpServer udp = new UdpServer(socket, udpDispatcher);
            MulticastPublisher multicast = new MulticastPublisher(config, rooms);
            CountDownLatch stopping = new CountDownLatch(1);
            CountDownLatch stopped = new CountDownLatch(1);
            Set<UUID> pendingFailures = ConcurrentHashMap.newKeySet();
            Thread hook = new Thread(() ->
            {
                stopping.countDown();
                try { stopped.await(60, TimeUnit.SECONDS); }
                catch(InterruptedException e) { Thread.currentThread().interrupt(); }
            }, "yah-shutdown");
            Runtime.getRuntime().addShutdownHook(hook);
            try
            {
                tcp.start();
                tls.start();
                try
                {
                    multicast.start();
                    scheduler.scheduleWithFixedDelay(multicast::announce, 0, 2, TimeUnit.SECONDS);
                }
                catch(java.io.IOException e)
                {
                    // Multicast is optional discovery; direct TCP/TLS still works.
                    System.err.println("[SERVER] Multicast unavailable: " + e.getMessage());
                }
                Thread.startVirtualThread(() -> { try { tcp.acceptLoop(); } finally { stopping.countDown(); } });
                Thread.startVirtualThread(() -> { try { tls.acceptLoop(); } finally { stopping.countDown(); } });
                Thread.startVirtualThread(() -> { try { udp.receiveLoop(); } finally { stopping.countDown(); } });
                scheduler.scheduleWithFixedDelay(() ->
                {
                    try
                    {
                        publisher.publishPending((room, error) ->
                        {
                            if(!pendingFailures.add(room.roomId)) return;
                            Runnable action = () ->
                            {
                                try
                                {
                                    if(error instanceof ProtocolException p && "WORLD_TOO_LARGE".equals(p.code))
                                    {
                                        try
                                        {
                                            var payload = JsonUtils.object();
                                            payload.put("code", "WORLD_TOO_LARGE");
                                            payload.put("message", "Snapshot exceeds stream limit");
                                            payload.put("fatal", false);
                                            publisher.broadcastReliable(room, "error", payload);
                                        }
                                        catch(RuntimeException ignored) {}
                                    }
                                    rooms.closeRoom(room, true);
                                }
                                finally { pendingFailures.remove(room.roomId); }
                            };
                            try { lifecycle.execute(action); }
                            catch(RejectedExecutionException e) { Thread.startVirtualThread(action); }
                        });
                    }
                    catch(RuntimeException e)
                    {
                        System.err.println("[SERVER] Publication worker error: " + e.getClass().getSimpleName());
                    }
                }, 0, 25, TimeUnit.MILLISECONDS);
                scheduler.scheduleWithFixedDelay(() ->
                {
                    for(Room room : rooms.listRunning())
                    {
                        var snapshot = room.pendingSnapshot.get();
                        if(snapshot == null) continue;
                        try
                        {
                            persistence.execute(() ->
                            {
                                try { repositories.documents().saveSnapshot(snapshot); }
                                catch(RuntimeException e) { System.err.println("[DB] Sample snapshot write failed"); }
                            });
                        }
                        catch(RejectedExecutionException e) { System.err.println("[DB] Sample snapshot skipped: queue unavailable"); }
                    }
                }, 5, 5, TimeUnit.SECONDS);
                scheduler.scheduleWithFixedDelay(udpDispatcher::expireDiagnosticEntries, 1, 1, TimeUnit.MINUTES);
                System.out.printf("YAH server %s: TCP %d, TLS %d, UDP %d%n", config.serverId(), config.tcpPort(), config.tlsPort(), config.udpPort());
                stopping.await();
            }
            finally
            {
                // Stop accepting/reading before releasing room and repository ownership.
                scheduler.shutdownNow();
                tcp.close();
                tls.close();
                udp.close();
                multicast.close();
                connections.shutdown();
                writers.shutdown();
                await(connections, 25);
                await(writers, 5);
                rooms.shutdown();
                lifecycle.shutdown();
                await(lifecycle, 15);
                // Retry any terminal room whose process was still alive on the first pass.
                rooms.shutdown();
                persistence.shutdown();
                await(persistence, 5);
                stopped.countDown();
                try { Runtime.getRuntime().removeShutdownHook(hook); }
                catch(IllegalStateException ignored) {}
            }
        }
    }

    private static ExecutorService boundedExecutor(String name, int capacity)
    {
        return new ThreadPoolExecutor(1, 1, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(capacity), Thread.ofPlatform().name(name).factory(), new ThreadPoolExecutor.AbortPolicy());
    }

    private static void await(ExecutorService executor, long seconds)
    {
        try
        {
            if(!executor.awaitTermination(seconds, TimeUnit.SECONDS))
            {
                executor.shutdownNow();
                if(!executor.awaitTermination(3, TimeUnit.SECONDS)) System.err.println("[SERVER] Worker termination not confirmed");
            }
        }
        catch(InterruptedException e)
        {
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }
}
