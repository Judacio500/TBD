package io.github.judacio500.yahplatform.server.room;

import io.github.judacio500.yahplatform.server.catalog.*;
import io.github.judacio500.yahplatform.server.session.*;
import io.github.judacio500.yahplatform.server.persistence.*;
import io.github.judacio500.yahplatform.server.protocol.JsonUtils;
import io.github.judacio500.yahplatform.server.protocol.ProtocolCodec;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;
import io.github.judacio500.yahplatform.server.config.ServerConfig;
import io.github.judacio500.yahplatform.server.network.ConnectionContext;
import com.fasterxml.jackson.databind.JsonNode;
import io.github.judacio500.yahplatform.sdk.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import com.fasterxml.jackson.databind.node.ObjectNode;

/* Own room registry and lifecycle; per-session then per-room lock order for admissions. Do not hold a global lock across SDK/DB IO. Schedule failures on lifecycle executor. Context and listener precede start; only admit after reliable room_joined queued. */
public final class RoomManager
{
    private final ConcurrentHashMap<UUID, Room> activeRooms = new ConcurrentHashMap<>();
    private final ServerConfig config;
    private final CatalogService catalog;
    private final Repositories repositories;
    private final SessionManager sessions;
    private final UdpChannelRegistry channels;
    private final SnapshotPublisher publisher;
    private final ExecutorService lifecycleExecutor;
    private final ExecutorService persistenceExecutor;
    private final Semaphore roomSlots;

    public RoomManager(ServerConfig config, CatalogService catalog, Repositories repositories, SessionManager sessions, UdpChannelRegistry channels, SnapshotPublisher publisher, ExecutorService lifecycleExecutor, ExecutorService persistenceExecutor)
    {
        this.config = config;
        this.catalog = catalog;
        this.repositories = repositories;
        this.sessions = sessions;
        this.channels = channels;
        this.publisher = publisher;
        this.lifecycleExecutor = lifecycleExecutor;
        this.persistenceExecutor = persistenceExecutor;
        this.roomSlots = new Semaphore(config.maxRooms());
    }

    public JoinResult createRoom(Session session, UUID gameId, String version)
    {
        requireActiveSession(session);
        GameDefinition game = database("Catalog lookup", () -> catalog.requirePublished(gameId, version));
        ObjectNode scene = database("Scene lookup", () -> repositories.worlds().findScene(game.worldId()).orElseThrow(() -> new ProtocolException("GAME_UNAVAILABLE", null, "Game scene unavailable", false)));
        Room room = new Room(UUID.randomUUID(), UUID.randomUUID(), game);
        RoomConfig roomConfig;

        try
        {
            roomConfig = new RoomConfig(room.roomId, game.gameId(), game.version(), game.worldId(), game.tickRate(), game.snapshotRate(), scene);
            if(game.command().isEmpty() || game.command().get(0).isBlank() || game.maxPlayers() < 1)
            {
                throw new IllegalArgumentException("Invalid game configuration");
            }
        }
        catch(IllegalArgumentException e)
        {
            throw new ProtocolException("GAME_UNAVAILABLE", null, "Invalid game configuration", false);
        }

        boolean registered = false;
        boolean completed = false;
        session.lifecycleLock.lock();

        try
        {
            requireFreeSession(session);
            room.lifecycleLock.lock();

            try
            {
                if(!roomSlots.tryAcquire())
                {
                    throw new ProtocolException("ROOM_FULL", null, "Server room capacity reached", false);
                }

                if(activeRooms.putIfAbsent(room.roomId, room) != null)
                {
                    roomSlots.release();
                    throw new ProtocolException("ROOM_CONFLICT", null, "Room identifier conflict", false);
                }

                registered = true;
                reserveMembership(room, session);
                databaseWrite("Room reservation", () -> repositories.lifecycle().reserveRoom(room));

                // Capture ownership before the SDK starts its workers or waits for ready.
                room.engine = RoomEngine.start(game.command(), game.directory(), roomConfig, listener(room), engine -> room.engine = engine);
                Snapshot snapshot = room.engine.joinPlayer(session.playerId);
                requireActiveSession(session);
                databaseWrite("Room activation", () -> repositories.lifecycle().markRunning(room, session));
                UdpChannel channel = channels.create(session, room.roomId);
                requireActiveSession(session);
                room.status = RoomStatus.RUNNING;
                publisher.track(room);
                publisher.offer(room, snapshot);
                completed = true;
                return new JoinResult(room, snapshot, channel);
            }
            finally
            {
                if(registered && !completed)
                {
                    room.status = RoomStatus.CLOSING;
                }
                room.lifecycleLock.unlock();
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
            if(registered && !completed)
            {
                cleanup(room, "Creation rollback", () -> closeRoom(room, true));
            }
        }
    }

    public JoinResult joinRoom(Session session, UUID roomId)
    {
        requireActiveSession(session);
        Room room = requireRoom(roomId);
        boolean reserved = false;
        boolean completed = false;
        session.lifecycleLock.lock();

        try
        {
            requireFreeSession(session);
            room.lifecycleLock.lock();

            try
            {
                if(room.status != RoomStatus.RUNNING || room.gameOver || room.engine == null)
                {
                    throw new ProtocolException("ROOM_CONFLICT", null, "Room is not accepting players", false);
                }
                if(room.participants.size() >= room.game.maxPlayers())
                {
                    throw new ProtocolException("ROOM_FULL", null, "Room is full", false);
                }

                reserveMembership(room, session);
                reserved = true;
                Snapshot snapshot = room.engine.joinPlayer(session.playerId);
                requireActiveSession(session);
                databaseWrite("Player admission", () -> repositories.lifecycle().join(room, session));
                UdpChannel channel = channels.create(session, roomId);
                requireActiveSession(session);
                publisher.offer(room, snapshot);
                completed = true;
                return new JoinResult(room, snapshot, channel);
            }
            finally
            {
                // If IPC or persistence failed after reservation, membership may be uncertain.
                if(reserved && !completed)
                {
                    room.status = RoomStatus.CLOSING;
                }
                room.lifecycleLock.unlock();
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
            if(reserved && !completed)
            {
                cleanup(room, "Admission rollback", () -> closeRoom(room, true));
            }
        }
    }

    public void confirmAdmission(Session session, JoinResult result)
    {
        // For direct local tests or callers that already hold both lifecycle locks.
        confirmAdmission(session, result, () -> true);
    }

    public void confirmAdmission(Session session, JoinResult result, BooleanSupplier enqueueResponse)
    {
        requireActiveSession(session);
        Room room = result.room();
        session.lifecycleLock.lock();

        try
        {
            room.lifecycleLock.lock();

            try
            {
                requireActiveSession(session);
                if(room.status != RoomStatus.RUNNING || room.gameOver || session.admitted || !room.roomId.equals(session.roomId) || room.participants.get(session.playerId) != session || channels.forSession(session).orElse(null) != result.channel() || !result.channel().active)
                {
                    throw new ProtocolException("ROOM_CONFLICT", null, "Admission is no longer valid", false);
                }

                // Queue room_joined before enabling any asynchronous publication.
                if(!enqueueResponse.getAsBoolean())
                {
                    throw new ProtocolException("ROOM_CONFLICT", null, "Could not queue admission response", true);
                }

                session.admitted = true;
            }
            finally
            {
                room.lifecycleLock.unlock();
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
        }
    }

    public void leaveRoom(Session session, UUID roomId)
    {
        requireActiveSession(session);
        removeMembership(session, roomId, false);
    }

    public void disconnect(Session session)
    {
        if(session == null)
        {
            return;
        }

        // SessionManager.invalidate must run first. Read the membership under its lock.
        removeMembership(session, null, true);
    }

    public Room requireRoom(UUID roomId)
    {
        Room room = activeRooms.get(roomId);

        if(room == null)
        {
            throw new ProtocolException("NOT_FOUND", null, "Room not found", false);
        }

        return room;
    }

    public Room requireMembership(Session session, UUID roomId)
    {
        if(session == null || !session.active)
        {
            throw new ProtocolException("UNAUTHORIZED", null, "Active session required", false);
        }

        if(!roomId.equals(session.roomId) || !session.admitted)
        {
            throw new ProtocolException("FORBIDDEN", null, "Room membership required", false);
        }

        Room room = requireRoom(roomId);

        if(room.status != RoomStatus.RUNNING)
        {
            throw new ProtocolException("ROOM_CONFLICT", null, "Room is not running", false);
        }

        if(room.participants.get(session.playerId) != session)
        {
            throw new ProtocolException("FORBIDDEN", null, "Invalid room membership", false);
        }

        return room;
    }

    public List<Room> listRunning(UUID gameId)
    {
        List<Room> rooms = new ArrayList<>();

        for(Room room : listRunning())
        {
            if(room.game.gameId().equals(gameId))
            {
                rooms.add(room);
            }
        }

        return rooms;
    }

    public List<Room> listRunning()
    {
        List<Room> rooms = new ArrayList<>();

        for(Room room : activeRooms.values())
        {
            if(room.status == RoomStatus.RUNNING)
            {
                rooms.add(room);
            }
        }

        return rooms;
    }

    public ObjectNode summary(Room room)
    {
        ObjectNode result = JsonUtils.object();

        result.put("room_id", room.roomId.toString());
        result.put("game_id", room.game.gameId().toString());
        result.put("game_version", room.game.version());
        result.put("players", room.participants.size());
        result.put("max_players", room.game.maxPlayers());
        result.put("status", room.status.name().toLowerCase(Locale.ROOT));

        return result;
    }

    public boolean sendInput(Session session, UUID roomId, long inputSeq, InputMode mode, ObjectNode controls)
    {
        if(inputSeq < 0 || inputSeq > JsonUtils.MAX_SEQ || mode == null || controls == null)
        {
            throw new ProtocolException("INVALID_PAYLOAD", null, "Invalid input", false);
        }

        if(session == null)
        {
            throw new ProtocolException("UNAUTHORIZED", null, "Active session required", false);
        }

        session.lifecycleLock.lock();

        try
        {
            Room room = requireMembership(session, roomId);

            room.lifecycleLock.lock();

            try
            {
                requireMembership(session, roomId);

                if(room.gameOver || room.engine == null)
                {
                    throw new ProtocolException("ROOM_CONFLICT", null, "Room cannot accept inputs", false);
                }

                if(mode == InputMode.EVENT && inputSeq <= session.lastEventSeq.get())
                {
                    throw new ProtocolException("INVALID_PAYLOAD", null, "Invalid input sequence", false);
                }

                boolean accepted = room.engine.sendInput(session.playerId, inputSeq, mode, controls);

                if(accepted && mode == InputMode.EVENT)
                {
                    session.lastEventSeq.set(inputSeq);
                }

                return accepted;
            }
            finally
            {
                room.lifecycleLock.unlock();
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
        }
    }

    public Snapshot resync(Session session, UUID roomId)
    {
        if(session == null)
        {
            throw new ProtocolException("UNAUTHORIZED", null, "Active session required", false);
        }

        session.lifecycleLock.lock();

        try
        {
            Room room = requireMembership(session, roomId);

            room.lifecycleLock.lock();

            try
            {
                requireMembership(session, roomId);

                RoomEngine engine = room.engine;

                if(engine == null)
                {
                    throw new ProtocolException("ENGINE_FAILED", null, "Engine unavailable", false);
                }

                Snapshot snapshot = engine.getLatestSnapshot();

                if(snapshot == null)
                {
                    throw new ProtocolException("ROOM_CONFLICT", null, "Snapshot unavailable", false);
                }

                return snapshot;
            }
            finally
            {
                room.lifecycleLock.unlock();
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
        }
    }

    public RoomListener listener(Room room)
    {
        return new RoomListener()
        {
            private final AtomicBoolean emergencyClose = new AtomicBoolean();

            private void submit(Runnable action)
            {
                try
                {
                    lifecycleExecutor.execute(action);
                }
                catch(RejectedExecutionException e)
                {
                    if(emergencyClose.compareAndSet(false, true))
                    {
                        System.err.println("[ROOM " + room.roomId + "] Lifecycle queue unavailable");
                        Thread.startVirtualThread(() -> closeRoom(room, true));
                    }
                }
            }

            @Override
            public void onSnapshot(Snapshot snapshot)
            {
                publisher.offer(room, snapshot);
            }

            @Override
            public void onGameEvent(ObjectNode event)
            {
                ObjectNode data = event.deepCopy();

                try
                {
                    persistenceExecutor.execute(() ->
                    {
                        cleanup(room, "Game event persistence", () -> repositories.documents().saveEvent(room.roomId, data));
                    });
                }
                catch(RejectedExecutionException e)
                {
                    System.err.println("[ROOM " + room.roomId + "] Event persistence queue unavailable");
                }

                if(JsonUtils.bool(data, "public"))
                {
                    submit(() ->
                    {
                        room.lifecycleLock.lock();

                        try
                        {
                            if(room.status != RoomStatus.RUNNING || room.gameOver)
                            {
                                return;
                            }
                        }
                        finally
                        {
                            room.lifecycleLock.unlock();
                        }

                        if(!cleanup(room, "Game event publication", () -> publisher.broadcastReliable(room, "game_event", data)))
                        {
                            closeRoom(room, true);
                        }
                    });
                }
            }

            @Override
            public void onGameOver(ObjectNode result)
            {
                ObjectNode data = result.deepCopy();

                submit(() ->
                {
                    handleGameOver(room, data);
                });
            }

            @Override
            public void onError(EngineException error)
            {
                System.err.println("[ROOM " + room.roomId + "] Engine error: " + error.code());
            }

            @Override
            public void onFailure(EngineException failure)
            {
                submit(() ->
                {
                    handleFailure(room, failure);
                });
            }
        };
    }

    public void handleGameOver(Room room, ObjectNode result)
    {
        boolean failed = false;

        room.lifecycleLock.lock();

        try
        {
            if(room.status != RoomStatus.RUNNING || room.gameOver)
            {
                return;
            }

            room.gameOver = true;

            try
            {
                JsonNode results = result.get("results");

                if(results == null || !results.isArray())
                {
                    throw new IllegalArgumentException("Invalid game results");
                }

                Set<UUID> resultPlayers = new HashSet<>();

                for(JsonNode entry : results)
                {
                    UUID playerId = JsonUtils.uuid(entry, "player_id");

                    if(!room.participants.containsKey(playerId) || !resultPlayers.add(playerId))
                    {
                        throw new IllegalArgumentException("Unknown result participant");
                    }

                    JsonUtils.integer(entry, "score", Integer.MIN_VALUE, Integer.MAX_VALUE);
                }

                long finalTick = JsonUtils.integer(result, "tick", 0, JsonUtils.MAX_SEQ);
                repositories.lifecycle().finish(room, result);
                ObjectNode event = JsonUtils.object();
                event.put("event_id", room.matchId.toString());
                event.put("tick", finalTick);
                event.put("name", "game_over");
                event.set("data", result.deepCopy());
                event.put("public", true);
                try
                {
                    persistenceExecutor.execute(() -> cleanup(room, "Game over document", () -> repositories.documents().saveEvent(room.roomId, event)));
                }
                catch(RejectedExecutionException e)
                {
                    System.err.println("[ROOM " + room.roomId + "] Game over document queue unavailable");
                }
            }
            catch(RuntimeException e)
            {
                failed = true;

                System.err.println("[ROOM " + room.roomId + "] Game result processing failed");

                e.printStackTrace();
            }
        }
        finally
        {
            room.lifecycleLock.unlock();
        }

        try
        {
            if(!failed)
            {
                publisher.broadcastReliable(room, "game_over", result);
            }
        }
        catch(RuntimeException e)
        {
            failed = true;

            System.err.println("[ROOM " + room.roomId + "] Game over publication failed");

            e.printStackTrace();
        }
        finally
        {
            closeRoom(room, failed);
        }
    }

    public void handleFailure(Room room, EngineException failure)
    {
        System.err.println("[ROOM " + room.roomId + "] Engine failure: " + failure.code() + " - " + failure.getMessage());

        closeRoom(room, true);
    }

    public void closeRoom(Room room, boolean failed)
    {
        List<Session> participants;
        List<ConnectionContext> connectionsToClose = new ArrayList<>();

        RoomEngine engine;

        room.lifecycleLock.lock();

        try
        {
            if(room.cleanupStarted)
            {
                return;
            }

            failed = failed || room.status == RoomStatus.FAILED;

            room.cleanupStarted = true;
            room.status = RoomStatus.CLOSING;

            participants = new ArrayList<>(room.participants.values());

            engine = room.engine;
        }
        finally
        {
            room.lifecycleLock.unlock();
        }

        ObjectNode payload = JsonUtils.object();

        payload.put("room_id", room.roomId.toString());
        payload.put("reason", failed ? "failed" : "closed");

        ObjectNode message = ProtocolCodec.message("room_closed", null, payload);

        failed |= !cleanup(room, "Publisher untrack", () -> publisher.untrack(room));

        room.pendingSnapshot.set(null);

        for(Session session : participants)
        {
            session.lifecycleLock.lock();

            try
            {
                if(!room.roomId.equals(session.roomId))
                {
                    continue;
                }

                boolean admitted = session.admitted;

                session.admitted = false;

                try
                {
                    boolean revoked = cleanup(room, "Channel revocation", () -> channels.revoke(session));

                    boolean cleared = cleanup(room, "Publication cleanup", () -> publisher.clear(session));

                    failed |= !revoked || !cleared;

                    Optional<ConnectionContext> connection = sessions.connection(session);

                    if(connection.isPresent())
                    {
                        ConnectionContext context = connection.get();

                        boolean disconnect = !revoked || !cleared;

                        if(admitted && !disconnect)
                        {
                            try
                            {
                                disconnect = !context.writer.send(message);
                            }
                            catch(RuntimeException e)
                            {
                                disconnect = true;

                                System.err.println("[ROOM " + room.roomId + "] Notification failed");

                                e.printStackTrace();
                            }
                        }

                        if(disconnect)
                        {
                            session.active = false;
                            connectionsToClose.add(context);
                        }
                    }
                }
                finally
                {
                    session.roomId = null;
                    session.lastEventSeq.set(-1);
                }
            }
            finally
            {
                session.lifecycleLock.unlock();
            }
        }

        for(ConnectionContext context : connectionsToClose)
        {
            cleanup(room, "Session invalidation", () -> sessions.invalidate(context));

            cleanup(room, "Connection close", () -> context.writer.close());
        }

        boolean terminated = engine == null;

        if(engine != null)
        {
            failed |= !cleanup(room, "Engine shutdown", engine::shutdown);

            terminated = engine.awaitTermination(3000);

            failed |= engine.hasFailed();

            if(!terminated)
            {
                failed = true;

                System.err.println("[ROOM " + room.roomId + "] Process termination not confirmed");
            }
        }

        try
        {
            repositories.lifecycle().closeRoom(room, failed);
        }
        catch(RuntimeException e)
        {
            failed = true;

            System.err.println("[ROOM " + room.roomId + "] Persistence cleanup failed");

            e.printStackTrace();
        }

        room.lifecycleLock.lock();

        try
        {
            room.participants.clear();
            room.pendingSnapshot.set(null);

            room.status = failed ? RoomStatus.FAILED : RoomStatus.CLOSED;

            if(terminated)
            {
                room.engine = null;

                if(activeRooms.remove(room.roomId, room))
                {
                    roomSlots.release();
                }
            }
            else
            {
                room.cleanupStarted = false;
            }
        }
        finally
        {
            room.lifecycleLock.unlock();
        }
    }

    public void shutdown()
    {
        List<Room> rooms = new ArrayList<>(activeRooms.values());

        for(Room room : rooms)
        {
            cleanup(room, "Room shutdown", () -> closeRoom(room, false));
        }

        if(!activeRooms.isEmpty())
        {
            System.err.println("[SERVER] Rooms pending cleanup: " + activeRooms.size());
        }
    }

    private void requireActiveSession(Session session)
    {
        if(session == null || !session.active)
        {
            throw new ProtocolException("UNAUTHORIZED", null, "Active session required", false);
        }
    }

    private void requireFreeSession(Session session)
    {
        requireActiveSession(session);
        if(session.roomId != null || session.admitted)
        {
            throw new ProtocolException("ROOM_CONFLICT", null, "Player already has a room", false);
        }
    }

    private void reserveMembership(Room room, Session session)
    {
        if(room.participants.putIfAbsent(session.playerId, session) != null)
        {
            throw new ProtocolException("ROOM_CONFLICT", null, "Player already belongs to room", false);
        }
        session.roomId = room.roomId;
        session.admitted = false;
        session.lastEventSeq.set(-1);
    }

    private void removeMembership(Session session, UUID requestedRoomId, boolean disconnecting)
    {
        Room room = null;
        boolean close = false;
        boolean failed = false;
        session.lifecycleLock.lock();

        try
        {
            if(!disconnecting)
            {
                requireActiveSession(session);
            }
            UUID roomId = session.roomId;
            if(roomId == null || (!disconnecting && !roomId.equals(requestedRoomId)))
            {
                if(disconnecting)
                {
                    return;
                }
                throw new ProtocolException("FORBIDDEN", null, "Room membership required", false);
            }
            room = activeRooms.get(roomId);
            if(room == null)
            {
                session.admitted = false;
                session.roomId = null;
                session.lastEventSeq.set(-1);
                channels.revoke(session);
                publisher.clear(session);
                if(!disconnecting)
                {
                    throw new ProtocolException("NOT_FOUND", null, "Room not found", false);
                }
                return;
            }

            room.lifecycleLock.lock();
            try
            {
                if(room.status != RoomStatus.RUNNING || room.gameOver)
                {
                    // A terminal operation owns membership cleanup.
                    if(!disconnecting)
                    {
                        throw new ProtocolException("ROOM_CONFLICT", null, "Room is closing", false);
                    }
                    return;
                }
                if(room.participants.get(session.playerId) != session)
                {
                    throw new ProtocolException("FORBIDDEN", null, "Invalid room membership", false);
                }

                boolean admitted = session.admitted;
                session.admitted = false;
                try
                {
                    channels.revoke(session);
                    publisher.clear(session);
                    room.engine.leavePlayer(session.playerId);
                    Room current = room;
                    databaseWrite("Player removal", () -> repositories.lifecycle().leave(current, session));
                    room.participants.remove(session.playerId, session);
                    session.roomId = null;
                    session.lastEventSeq.set(-1);
                    if(room.participants.isEmpty())
                    {
                        room.status = RoomStatus.CLOSING;
                        close = true;
                    }
                }
                catch(RuntimeException e)
                {
                    // Retain the reservation and notification eligibility for terminal cleanup.
                    room.status = RoomStatus.CLOSING;
                    session.admitted = admitted;
                    close = true;
                    failed = true;
                    if(!disconnecting)
                    {
                        throw e;
                    }
                    System.err.println("[ROOM " + room.roomId + "] Player removal failed");
                    e.printStackTrace();
                }
            }
            finally
            {
                room.lifecycleLock.unlock();
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
            if(close)
            {
                closeRoom(room, failed);
            }
        }
    }

    private <T> T database(String operation, java.util.function.Supplier<T> action)
    {
        try
        {
            return action.get();
        }
        catch(ProtocolException e)
        {
            throw e;
        }
        catch(RuntimeException e)
        {
            System.err.println("[DB] " + operation + " failed");
            e.printStackTrace();
            throw new ProtocolException("DB_ERROR", null, "Database operation failed", false);
        }
    }

    private void databaseWrite(String operation, Runnable action)
    {
        database(operation, () ->
        {
            action.run();
            return null;
        });
    }

    private boolean cleanup(Room room, String operation, Runnable action)
    {
        try
        {
            action.run();

            return true;
        }
        catch(RuntimeException e)
        {
            System.err.println("[ROOM " + room.roomId + "] " + operation + " failed");

            e.printStackTrace();

            return false;
        }
    }
}
