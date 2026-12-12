package io.github.judacio500.yahplatform.server.room;

import io.github.judacio500.yahplatform.server.session.*;
import io.github.judacio500.yahplatform.server.network.*;
import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;
import io.github.judacio500.yahplatform.sdk.Snapshot;
import java.util.function.BiConsumer;
import java.net.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import com.fasterxml.jackson.databind.node.ObjectNode;

public final class SnapshotPublisher
{
    private static final long TLS_INTERVAL = 100_000_000L;

    private final SessionManager sessions;
    private final UdpChannelRegistry channels;
    private final DatagramSocket udpSocket;

    private final ConcurrentHashMap<UUID, Room> tracked = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> lastTlsPublication = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, Long> lastPublishedSeq = new ConcurrentHashMap<>();

    public SnapshotPublisher(SessionManager sessions, UdpChannelRegistry channels, DatagramSocket udpSocket)
    {
        this.sessions = sessions;
        this.channels = channels;
        this.udpSocket = udpSocket;
    }

    public void track(Room room)
    {
        if(room.status == RoomStatus.RUNNING)
        {
            tracked.put(room.roomId, room);
        }
    }

    public void untrack(Room room)
    {
        tracked.remove(room.roomId, room);
        room.pendingSnapshot.set(null);
    }

    public void offer(Room room, Snapshot snapshot)
    {
        if(snapshot == null || !room.roomId.equals(snapshot.roomId()) || room.gameOver || (room.status != RoomStatus.STARTING && room.status != RoomStatus.RUNNING))
        {
            return;
        }

        room.pendingSnapshot.accumulateAndGet(snapshot, (old, next) -> old == null || next.seq() > old.seq() ? next : old);

        if(room.status != RoomStatus.STARTING && room.status != RoomStatus.RUNNING)
        {
            room.pendingSnapshot.set(null);
        }
    }

    public void clear(Session session)
    {
        session.lifecycleLock.lock();
        try
        {
            lastTlsPublication.remove(session.sessionId);
            lastPublishedSeq.remove(session.sessionId);
            sessions.connection(session).ifPresent(context -> context.writer.discardLatest());
        }
        finally
        {
            session.lifecycleLock.unlock();
        }
    }

    private boolean canPublish(Room room, Session session)
    {
        return room.status == RoomStatus.RUNNING && tracked.get(room.roomId) == room && session.active && session.admitted && room.roomId.equals(session.roomId) && room.participants.get(session.playerId) == session;
    }

    private ObjectNode fullSnapshot(Snapshot snapshot)
    {
        ObjectNode message = ProtocolCodec.message("snapshot_full", null, snapshot.toJson());

        try
        {
            JsonUtils.encode(message);
            return message;
        }
        catch(IllegalArgumentException e)
        {
            throw new ProtocolException("WORLD_TOO_LARGE", null, "Snapshot exceeds stream limit", false);
        }
    }

    private void closeRejected(ConnectionContext context)
    {
        if(context != null)
        {
            try
            {
                sessions.invalidate(context);
            }
            finally
            {
                context.writer.close();
            }
        }
    }

    public void publishTo(Room room, Session session, Snapshot snapshot)
    {
        UdpChannel channel = null;
        InetSocketAddress endpoint = null;
        byte[] bytes = null;

        session.lifecycleLock.lock();

        try
        {
            if(snapshot == null || !canPublish(room, session) || room.gameOver || !room.roomId.equals(snapshot.roomId()) || snapshot.seq() <= lastPublishedSeq.getOrDefault(session.sessionId, -1L))
                return;

            channel = channels.forSession(session).orElse(null);

            if(channel != null)
                synchronized(channel)
                {
                    if(channel.active && channel.endpoint != null && room.roomId.equals(channel.roomId) && channel.nextSent.get() <= JsonUtils.MAX_SEQ)
                    {
                        endpoint = channel.endpoint;

                        ObjectNode payload = JsonUtils.object();

                        payload.put("channel_id", channel.channelId.toString());
                        payload.put("room_id", room.roomId.toString());
                        payload.put("seq", channel.nextSent.getAndIncrement());
                        payload.set("snapshot", snapshot.toJson());

                        ObjectNode message = ProtocolCodec.message("snapshot", null, payload);
                    
                        try
                        {
                            bytes = UdpCodec.encode(message, channel.key());                  
                        }
                        catch(IllegalArgumentException e)
                        {

                        }
                    }
                }
        }
        finally
        {
            session.lifecycleLock.unlock();
        }

        if(!canPublish(room, session) || room.gameOver || channels.forSession(session).orElse(null) != channel)
        {
            return;
        }
        
        if(bytes == null)
        {
            publishTls(room, session, snapshot, channel);
            return;
        }
            

        DatagramPacket packet = new DatagramPacket(bytes, bytes.length, endpoint);

        try
        {
            udpSocket.send(packet);
        }
        catch(IOException e)
        {
            publishTls(room, session, snapshot, channel);
            return;
        }

        session.lifecycleLock.lock();

        try
        {
            if(canPublish(room, session) && !room.gameOver && channels.forSession(session).orElse(null) == channel)
            {
                lastPublishedSeq.put(session.sessionId, snapshot.seq());
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
        }

    }

    private void publishTls(Room room, Session session, Snapshot snapshot, UdpChannel expectedChannel)
    {
        ConnectionContext rejected = null;

        session.lifecycleLock.lock();

        try
        {
            if(!canPublish(room, session) || room.gameOver)
            {
                return;
            }

            if(channels.forSession(session).orElse(null) != expectedChannel)
            {
                return;
            }

            if(snapshot.seq() <= lastPublishedSeq.getOrDefault(session.sessionId, -1L))
            {
                return;
            }

            long now = System.nanoTime();
            Long last = lastTlsPublication.get(session.sessionId);

            if(last != null && now - last < TLS_INTERVAL)
            {
                return;
            }

            ConnectionContext context = sessions.connection(session).orElse(null);

            if(context == null)
            {
                return;
            }

            if(context.writer.sendLatest(fullSnapshot(snapshot)))
            {
                lastTlsPublication.put(session.sessionId, now);
                lastPublishedSeq.put(session.sessionId, snapshot.seq());
            }
            else
            {
                session.active = false;
                rejected = context;
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
        }

        closeRejected(rejected);
    }

    public void publishPending()
    {
        publishPending((room, error) -> { throw error; });
    }

    public void publishPending(BiConsumer<Room, RuntimeException> onFailure)
    {
        for(Room room : tracked.values())
        {
            if(room.status != RoomStatus.RUNNING || room.gameOver)
                continue;
            Snapshot snapshot = room.pendingSnapshot.get();

            if(snapshot == null)
                continue;
            
            try
            {
                fullSnapshot(snapshot);

                for(Session session : room.participants.values())
                {
                    publishTo(room, session, snapshot);
                }
            }
            catch(RuntimeException e)
            {
                onFailure.accept(room, e);
            }
        }
    }

    public void broadcastReliable(Room room, String type, ObjectNode payload)
    {
        ObjectNode message = ProtocolCodec.message(type, null, payload);
        JsonUtils.encode(message);

        for(Session session : room.participants.values())
        {
            ConnectionContext rejected = null;

            session.lifecycleLock.lock();

            try
            {
                if(!canPublish(room, session))
                    continue;

                ConnectionContext context = sessions.connection(session).orElse(null);

                if(context == null)
                    continue;

                if(!context.writer.send(message))
                {
                    session.active = false;
                    rejected = context;
                }
            }
            finally
            {
                session.lifecycleLock.unlock();
            }

            closeRejected(rejected);
        }
    }
}