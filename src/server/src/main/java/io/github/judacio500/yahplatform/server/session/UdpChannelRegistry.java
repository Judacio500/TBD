package io.github.judacio500.yahplatform.server.session;

import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.server.security.HmacUtils;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/* One authenticated UDP channel per membership, including pending admissions. */
public final class UdpChannelRegistry
{
    private final ConcurrentHashMap<UUID, UdpChannel> byId = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<UUID, UdpChannel> bySession = new ConcurrentHashMap<>();

    public UdpChannelRegistry() {}

    public UdpChannel create(Session session, UUID roomId)
    {
        session.lifecycleLock.lock();
        try
        {
            if(!session.active || !roomId.equals(session.roomId) || session.admitted || bySession.containsKey(session.sessionId))
            {
                throw new ProtocolException("ROOM_CONFLICT", null, "Invalid channel reservation", false);
            }
            UdpChannel channel = new UdpChannel(UUID.randomUUID(), roomId, session, HmacUtils.newKey());
            if(byId.putIfAbsent(channel.channelId, channel) != null)
            {
                throw new IllegalStateException("Duplicate channel identifier");
            }
            bySession.put(session.sessionId, channel);
            return channel;
        }
        finally
        {
            session.lifecycleLock.unlock();
        }
    }

    public Optional<UdpChannel> find(UUID channelId)
    {
        UdpChannel channel = byId.get(channelId);
        return channel != null && channel.active ? Optional.of(channel) : Optional.empty();
    }

    public Optional<UdpChannel> forSession(Session session)
    {
        UdpChannel channel = bySession.get(session.sessionId);
        return channel != null && channel.active && channel.session == session && channel.roomId.equals(session.roomId) ? Optional.of(channel) : Optional.empty();
    }

    public Optional<UdpChannel> authenticate(UdpCodec.Datagram datagram, InetSocketAddress source)
    {
        if(datagram == null || source == null || source.isUnresolved())
        {
            return Optional.empty();
        }
        try
        {
            ProtocolMessage message = datagram.message();
            boolean bind = message.type().equals("udp_bind");
            if(!bind && !message.type().equals("input"))
            {
                return Optional.empty();
            }
            UUID channelId = JsonUtils.uuid(message.payload(), "channel_id");
            UdpChannel channel = byId.get(channelId);
            if(channel == null || !channel.active || !datagram.authentic(channel.key()))
            {
                return Optional.empty();
            }
            UUID roomId = JsonUtils.uuid(message.payload(), "room_id");
            long seq = JsonUtils.integer(message.payload(), "seq", 0, JsonUtils.MAX_SEQ);
            if(!bind)
            {
                JsonUtils.requireObject(message.payload().get("controls"), "controls");
            }
            synchronized(channel)
            {
                Session session = channel.session;
                if(!channel.active || bySession.get(session.sessionId) != channel || !session.active || !session.admitted || !channel.roomId.equals(roomId) || !roomId.equals(session.roomId) || seq <= channel.lastReceived)
                {
                    return Optional.empty();
                }
                if(!bind && !source.equals(channel.endpoint))
                {
                    return Optional.empty();
                }
                if(bind)
                {
                    channel.endpoint = source;
                }
                channel.lastReceived = seq;
                return Optional.of(channel);
            }
        }
        catch(IllegalArgumentException | ProtocolException e)
        {
            return Optional.empty();
        }
    }

    public void revoke(Session session)
    {
        session.lifecycleLock.lock();
        try
        {
            UdpChannel channel = bySession.get(session.sessionId);
            if(channel != null && channel.session == session)
            {
                revokeChannel(channel);
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
        }
    }

    public void revokeRoom(UUID roomId)
    {
        // The caller must have stopped new admissions to this room.
        for(UdpChannel channel : byId.values())
        {
            if(channel.roomId.equals(roomId))
            {
                channel.session.lifecycleLock.lock();
                try
                {
                    revokeChannel(channel);
                }
                finally
                {
                    channel.session.lifecycleLock.unlock();
                }
            }
        }
    }

    private void revokeChannel(UdpChannel channel)
    {
        synchronized(channel)
        {
            channel.active = false;
            channel.endpoint = null;
            byId.remove(channel.channelId, channel);
            bySession.remove(channel.session.sessionId, channel);
        }
    }
}
