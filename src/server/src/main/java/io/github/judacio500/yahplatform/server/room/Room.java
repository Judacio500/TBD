package io.github.judacio500.yahplatform.server.room;

import io.github.judacio500.yahplatform.server.catalog.GameDefinition;
import io.github.judacio500.yahplatform.server.session.Session;
import io.github.judacio500.yahplatform.sdk.*;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;
import java.util.concurrent.atomic.AtomicReference;

/* Owns one process and membership. LifecycleLock serializes lifecycle operations per room; callbacks must never acquire it synchronously. Participants include pending reservations. */
public final class Room
{
    public final UUID roomId;
    public final UUID matchId;
    public final GameDefinition game;
    public final ReentrantLock lifecycleLock = new ReentrantLock();
    public final ConcurrentHashMap<UUID, Session> participants = new ConcurrentHashMap<>();
    public final AtomicReference<Snapshot> pendingSnapshot = new AtomicReference<>();
    public volatile RoomStatus status = RoomStatus.STARTING;
    public volatile RoomEngine engine;
    public volatile boolean gameOver;
    public boolean cleanupStarted;

    public Room(UUID roomId, UUID matchId, GameDefinition game)
    {
        this.roomId = roomId;
        this.matchId = matchId;
        this.game = game;
    }
}
