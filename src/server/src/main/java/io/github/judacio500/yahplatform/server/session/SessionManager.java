package io.github.judacio500.yahplatform.server.session;

import io.github.judacio500.yahplatform.server.network.ConnectionContext;
import io.github.judacio500.yahplatform.server.persistence.LifecycleRepository;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/* Own active identity and connection associations. Login reservation is atomic per player. Invalidate before room cleanup; never wait on IO while holding global registry lock. */
public final class SessionManager
{
    private final LifecycleRepository persistence;
    private final ConcurrentHashMap<UUID, Session> byPlayer = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, ConnectionContext> connections = new ConcurrentHashMap<>();

    public SessionManager(LifecycleRepository persistence)
    {
        this.persistence = persistence;
    }

    public Session open(ConnectionContext context, UUID playerId,
                        String username, String role)
    {
        synchronized(context)
        {
            if(!context.secure)
            {
                throw new ProtocolException(
                    "FORBIDDEN", null,
                    "Secure connection required", false
                );
            }

            if(context.closing || context.session != null)
            {
                throw new ProtocolException(
                    "FORBIDDEN", null,
                    "Invalid connection state", false
                );
            }

            UUID sessionId = UUID.randomUUID();
            Session session = new Session(
                sessionId, playerId, username, role
            );

            session.active = false;

            Session previous = byPlayer.putIfAbsent(playerId, session);

            if(previous != null)
            {
                throw new ProtocolException(
                    "FORBIDDEN", null,
                    "Player already authenticated", false
                );
            }

            try
            {
                persistence.openSession(session);
            }
            catch(RuntimeException e)
            {
                byPlayer.remove(playerId, session);

                throw new ProtocolException(
                    "DB_ERROR", null,
                    "Could not persist session", false
                );
            }

            connections.put(sessionId, context);
            context.session = session;
            session.active = true;

            return session;
        }
    }

    public Session require(ConnectionContext context)
    {
        Session session = context.session;

        if(!context.secure)
        {
            throw new ProtocolException(
                "FORBIDDEN", null,
                "Secure connection required", false
            );
        }

        if(context.closing || session == null || !session.active)
        {
            throw new ProtocolException(
                "UNAUTHORIZED", null,
                "Active session required", false
            );
        }

        return session;
    }

    public Optional<ConnectionContext> connection(Session session)
    {
        ConnectionContext conn = connections.get(session.sessionId);

        if(!session.active || conn == null || conn.closing || conn.session != session)
        {
            return Optional.empty();
        }

        return Optional.of(conn);
    }

    public void invalidate(ConnectionContext context)
    {
        synchronized(context)
        {
            context.closing = true;

            if(context.session != null)
                context.session.active = false;
        }
    }

    public void close(ConnectionContext context)
    {
        synchronized(context)
        {
            context.closing = true;

            Session session = context.session;

            if(session == null)
            {
                return;
            }

            session.active = false;

            try
            {
                persistence.closeSession(session);
            }
            finally
            {
                connections.remove(session.sessionId, context);
                byPlayer.remove(session.playerId, session);
                context.session = null;
            }
        }
    }

    public List<Session> activeSessions()
    {
        List<Session> sessions = new ArrayList<>();

        for(Session session : byPlayer.values())
        {
            if(session.active)
            {
                sessions.add(session);
            }
        }

        return sessions;
    }
}
