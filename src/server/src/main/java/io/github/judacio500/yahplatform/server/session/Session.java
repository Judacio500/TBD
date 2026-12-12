package io.github.judacio500.yahplatform.server.session;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.locks.ReentrantLock;

/* Authenticated TLS session. Server owns membership transitions and independent reliable input sequence. Never accept caller-supplied identity. */
public final class Session
{
    public final UUID sessionId;
    public final UUID playerId;
    public final String username;
    public final String role;
    public final ReentrantLock lifecycleLock = new ReentrantLock();
    public volatile UUID roomId;
    public volatile boolean active = true;
    public volatile boolean admitted;
    public final AtomicLong lastEventSeq = new AtomicLong(-1);

    public Session(UUID sessionId, UUID playerId, String username, String role)
    {
        this.sessionId = sessionId;
        this.playerId = playerId;
        this.username = username;
        this.role = role;
    }
}
