package io.github.judacio500.yahplatform.server.persistence;

import io.github.judacio500.yahplatform.server.room.Room;
import io.github.judacio500.yahplatform.server.session.Session;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;

/* SQL transactions for rooms, matches, participants and sessions. Calls are synchronous and must fail explicitly on persistence errors. */
public interface LifecycleRepository
{
    void openSession(Session session);
    void closeSession(Session session);
    void reserveRoom(Room room);
    void markRunning(Room room, Session firstPlayer);
    void join(Room room, Session session);
    void leave(Room room, Session session);
    void finish(Room room, ObjectNode result);
    void closeRoom(Room room, boolean failed);
}
