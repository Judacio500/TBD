package io.github.judacio500.yahplatform.server.persistence;

import io.github.judacio500.yahplatform.server.catalog.GameDefinition;
import io.github.judacio500.yahplatform.server.room.Room;
import io.github.judacio500.yahplatform.server.session.Session;
import io.github.judacio500.yahplatform.server.protocol.JsonUtils;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.judacio500.yahplatform.sdk.Snapshot;
import java.util.*;

/* Development-only repository implementations. Atomic operations within this object, no disk persistence. Not a substitute for SQL constraints or transactions. */
public final class InMemoryRepositories implements UserRepository, CatalogRepository, WorldRepository,
    LifecycleRepository, DocumentRepository
{
    private final Map<String, User> users = new HashMap<>();
    private final Map<UUID, GameDefinition> games = new HashMap<>();
    private final Map<UUID, ObjectNode> scenes = new HashMap<>();
    private final Set<UUID> sessions = new HashSet<>();
    private final Map<UUID, Set<UUID>> rooms = new HashMap<>();
    private final Set<UUID> finished = new HashSet<>();
    private final Map<UUID, ObjectNode> events = new HashMap<>();
    private final Map<UUID, Snapshot> latest = new HashMap<>();

    public Repositories bundle() { return new Repositories(this, this, this, this, this); }

    public synchronized void seed(GameDefinition game, ObjectNode scene)
    {
        games.put(game.gameId(), game);
        scenes.put(game.worldId(), scene.deepCopy());
    }
    @Override public synchronized Optional<User> findByUsername(String username) { return Optional.ofNullable(users.get(username)); }
    @Override public synchronized void insert(User user)
    {
        if(users.putIfAbsent(user.username(), user) != null)
        {
            throw new IllegalStateException("Username already exists");
        }
    }
    @Override public synchronized List<GameDefinition> published() { return List.copyOf(games.values()); }
    @Override public synchronized Optional<GameDefinition> findPublished(UUID gameId, String version)
    {
        return Optional.ofNullable(games.get(gameId)).filter(game -> game.version().equals(version));
    }
    @Override public synchronized Optional<ObjectNode> findScene(UUID worldId)
    {
        return Optional.ofNullable(scenes.get(worldId)).map(ObjectNode::deepCopy);
    }
    @Override public synchronized void openSession(Session session)
    {
        if(!sessions.add(session.sessionId)) { throw new IllegalStateException("Duplicate session"); }
    }
    @Override public synchronized void closeSession(Session session) { sessions.remove(session.sessionId); }
    @Override public synchronized void reserveRoom(Room room)
    {
        if(rooms.putIfAbsent(room.roomId, new HashSet<>()) != null) { throw new IllegalStateException("Duplicate room"); }
    }
    @Override public synchronized void markRunning(Room room, Session firstPlayer) { join(room, firstPlayer); }
    @Override public synchronized void join(Room room, Session session)
    {
        Set<UUID> members = rooms.get(room.roomId);
        if(members == null || !members.add(session.playerId)) { throw new IllegalStateException("Invalid membership"); }
    }
    @Override public synchronized void leave(Room room, Session session)
    {
        Set<UUID> members = rooms.get(room.roomId);
        if(members != null) { members.remove(session.playerId); }
    }
    @Override public synchronized void finish(Room room, ObjectNode result) { finished.add(room.roomId); }
    @Override public synchronized void closeRoom(Room room, boolean failed) { rooms.remove(room.roomId); }
    @Override public synchronized void saveSnapshot(Snapshot snapshot)
    {
        latest.merge(snapshot.roomId(), snapshot, (a,b) -> a.seq() >= b.seq() ? a : b);
    }
    @Override public synchronized void saveEvent(UUID roomId, ObjectNode event)
    {
        events.putIfAbsent(JsonUtils.uuid(event, "event_id"), event.deepCopy());
    }
}
