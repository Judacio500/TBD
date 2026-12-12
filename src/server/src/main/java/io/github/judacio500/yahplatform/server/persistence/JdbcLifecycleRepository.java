package io.github.judacio500.yahplatform.server.persistence;


import java.sql.*;
import java.util.*;
import io.github.judacio500.yahplatform.server.room.Room;
import io.github.judacio500.yahplatform.server.session.Session;
import io.github.judacio500.yahplatform.server.protocol.*;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

public final class JdbcLifecycleRepository implements LifecycleRepository
{
    private final JdbcStore store;
    JdbcLifecycleRepository(JdbcStore store) { this.store = store; }

    @Override public void openSession(Session session)
    {
        store.transaction(c ->
        {
            JdbcStore.requireOne(JdbcStore.update(c, "INSERT INTO sessions(session_id,user_id,status) SELECT ?,user_id,'active' FROM users WHERE user_id=? AND active", session.sessionId, session.playerId));
            return null;
        });
    }

    @Override public void closeSession(Session session)
    {
        store.transaction(c ->
        {
            JdbcStore.update(c,"UPDATE sessions SET status='closed',ended_at=now() WHERE session_id=? AND status='active'",session.sessionId);
            return null;
        });
    }

    @Override public void reserveRoom(Room room)
    {
        store.transaction(c ->
        {
            JdbcStore.requireOne(JdbcStore.update(c,"INSERT INTO rooms(room_id,game_id,game_version,status,max_players) SELECT ?,v.game_id,v.game_version,'starting',? FROM game_versions v JOIN games g USING(game_id) WHERE v.game_id=? AND v.game_version=? AND v.status='published' AND g.active",room.roomId,room.game.maxPlayers(),room.game.gameId(),room.game.version()));
            JdbcStore.requireOne(JdbcStore.update(c,"INSERT INTO matches(match_id,room_id,status) VALUES(?,?,'running')",room.matchId,room.roomId));
            return null;
        });
    }

    @Override public void markRunning(Room room, Session firstPlayer)
    {
        store.transaction(c ->
        {
            JdbcStore.requireOne(JdbcStore.update(c,"UPDATE rooms SET status='running' WHERE room_id=? AND status='starting'",room.roomId));
            JdbcStore.requireOne(JdbcStore.update(c,"UPDATE matches SET started_at=now() WHERE match_id=? AND status='running'",room.matchId));
            admit(c,room,firstPlayer);
            return null;
        });
    }

    @Override public void join(Room room, Session session)
    {
        store.transaction(c -> { admit(c,room,session); return null; });
    }

    private void admit(Connection c, Room room, Session session) throws SQLException
    {
        // Lock the SQL room row to serialize membership reservations as well.
        int maxPlayers;
        try(PreparedStatement s = c.prepareStatement("SELECT max_players FROM rooms WHERE room_id=? AND status='running' FOR UPDATE"))
        {
            s.setObject(1,room.roomId);
            try(ResultSet r = s.executeQuery())
            {
                if(!r.next()) throw new SQLException("Room is not running","P0001");
                maxPlayers = r.getInt(1);
            }
        }
        try(PreparedStatement s = c.prepareStatement("SELECT count(*) FROM match_players WHERE match_id=? AND left_at IS NULL"))
        {
            s.setObject(1,room.matchId);
            try(ResultSet r = s.executeQuery())
            {
                r.next();
                if(r.getLong(1) >= maxPlayers) throw new ProtocolException("ROOM_FULL",null,"Room is full",false);
            }
        }
        JdbcStore.requireOne(JdbcStore.update(c,"INSERT INTO match_players(match_id,user_id) SELECT m.match_id,s.user_id FROM matches m JOIN sessions s ON s.session_id=? AND s.status='active' WHERE m.match_id=? AND m.status='running' AND s.user_id=? ON CONFLICT(match_id,user_id) DO UPDATE SET left_at=NULL WHERE match_players.left_at IS NOT NULL",session.sessionId,room.matchId,session.playerId));
    }

    @Override public void leave(Room room, Session session)
    {
        store.transaction(c ->
        {
            JdbcStore.update(c,"UPDATE match_players SET left_at=now() WHERE match_id=? AND user_id=? AND left_at IS NULL",room.matchId,session.playerId);
            return null;
        });
    }

    @Override public void finish(Room room, ObjectNode result)
    {
        store.transaction(c ->
        {
            JdbcStore.requireOne(JdbcStore.update(c,"UPDATE matches SET status='finished',ended_at=now() WHERE match_id=? AND status='running'",room.matchId));
            JsonNode results = result.get("results");
            if(results == null || !results.isArray()) throw new IllegalArgumentException("Invalid results");
            Set<UUID> seen = new HashSet<>();
            for(JsonNode entry : results)
            {
                UUID player = JsonUtils.uuid(entry,"player_id");
                if(!seen.add(player)) throw new IllegalArgumentException("Duplicate result");
                int score = (int)JsonUtils.integer(entry,"score",Integer.MIN_VALUE,Integer.MAX_VALUE);
                JdbcStore.requireOne(JdbcStore.update(c,"UPDATE match_players SET score=? WHERE match_id=? AND user_id=?",score,room.matchId,player));
            }
            return null;
        });
    }

    @Override public void closeRoom(Room room, boolean failed)
    {
        store.transaction(c ->
        {
            JdbcStore.update(c,"UPDATE rooms SET status=?,closed_at=COALESCE(closed_at,now()) WHERE room_id=? AND status NOT IN ('closed','failed')",failed ? "failed" : "closed",room.roomId);
            JdbcStore.update(c,"UPDATE matches SET status='aborted',ended_at=now() WHERE match_id=? AND status='running'",room.matchId);
            JdbcStore.update(c,"UPDATE match_players SET left_at=now() WHERE match_id=? AND left_at IS NULL",room.matchId);
            return null;
        });
    }

    void recoverInterruptedServer()
    {
        store.transaction(c ->
        {
            JdbcStore.update(c,"UPDATE match_players SET left_at=now() WHERE left_at IS NULL");
            JdbcStore.update(c,"UPDATE matches SET status='aborted',ended_at=now() WHERE status='running'");
            JdbcStore.update(c,"UPDATE rooms SET status='failed',closed_at=now() WHERE status NOT IN ('closed','failed')");
            JdbcStore.update(c,"UPDATE sessions SET status='closed',ended_at=now() WHERE status='active'");
            return null;
        });
    }
}
