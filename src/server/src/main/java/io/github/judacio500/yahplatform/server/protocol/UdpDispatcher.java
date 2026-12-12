package io.github.judacio500.yahplatform.server.protocol;

import io.github.judacio500.yahplatform.server.room.*;
import io.github.judacio500.yahplatform.server.session.*;
import io.github.judacio500.yahplatform.sdk.InputMode;
import io.github.judacio500.yahplatform.sdk.EngineException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.*;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

public final class UdpDispatcher
{
    private final RoomManager rooms;
    private final UdpChannelRegistry channels;
    private final DatagramSocket socket;
    private final ConcurrentHashMap<InetAddress, Long> lastDiagnostic = new ConcurrentHashMap<>();

    public UdpDispatcher(RoomManager rooms, UdpChannelRegistry channels, DatagramSocket socket)
    {
        this.rooms = rooms;
        this.channels = channels;
        this.socket = socket;
    }

    public void dispatch(byte[] bytes, int offset, int length, InetSocketAddress source) throws IOException
    {
        if(bytes == null || source == null || source.isUnresolved() || offset < 0 || length < 0 || offset > bytes.length - length || length > UdpCodec.MAX_DATAGRAM)
        {
            return;
        }
        if(length == UdpCodec.DIAG_PING.length && Arrays.equals(bytes, offset, offset + length, UdpCodec.DIAG_PING, 0, UdpCodec.DIAG_PING.length))
        {
            diagnostic(source);
            return;
        }
        try
        {
            UdpCodec.Datagram datagram = UdpCodec.decode(bytes, offset, length);
            UdpChannel channel = channels.authenticate(datagram, source).orElse(null);
            if(channel == null)
            {
                return;
            }
            if("udp_bind".equals(datagram.message().type()))
            {
                bind(channel, source);
                return;
            }
            Session session = channel.session;
            // State is replaceable: never block all rooms on a busy membership or engine.
            if(!session.lifecycleLock.tryLock())
            {
                return;
            }
            try
            {
                if(!current(channel, source))
                {
                    return;
                }
                Room room = rooms.requireMembership(session, channel.roomId);
                if(!room.lifecycleLock.tryLock())
                {
                    return;
                }
                try
                {
                    if(!current(channel, source) || room.gameOver)
                    {
                        return;
                    }
                    ObjectNode payload = datagram.message().payload();
                    long seq = JsonUtils.integer(payload, "seq", 0, JsonUtils.MAX_SEQ);
                    ObjectNode controls = JsonUtils.requireObject(payload.get("controls"), "controls");
                    rooms.sendInput(session, channel.roomId, seq, InputMode.STATE, controls);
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
        catch(IllegalArgumentException | ProtocolException | EngineException ignored)
        {
            // Untrusted, stale or overloaded UDP is intentionally silent.
        }
    }

    private boolean current(UdpChannel channel, InetSocketAddress source)
    {
        Session session = channel.session;
        return channel.active && session.active && session.admitted && channel.roomId.equals(session.roomId) && channels.forSession(session).orElse(null) == channel && source.equals(channel.endpoint);
    }

    public void bind(UdpChannel channel, InetSocketAddress source) throws IOException
    {
        byte[] response;
        Session session = channel.session;
        if(!session.lifecycleLock.tryLock())
        {
            return;
        }
        try
        {
            synchronized(channel)
            {
                if(!current(channel, source) || channel.nextSent.get() > JsonUtils.MAX_SEQ)
                {
                    return;
                }
                ObjectNode payload = JsonUtils.object();
                payload.put("channel_id", channel.channelId.toString());
                payload.put("room_id", channel.roomId.toString());
                payload.put("seq", channel.nextSent.getAndIncrement());
                response = UdpCodec.encode(ProtocolCodec.message("udp_bound", null, payload), channel.key());
            }
        }
        finally
        {
            session.lifecycleLock.unlock();
        }
        if(current(channel, source))
        {
            socket.send(new DatagramPacket(response, response.length, source));
        }
    }

    public void diagnostic(InetSocketAddress source) throws IOException
    {
        InetAddress ip = source.getAddress();
        if(ip == null || !(ip.isLoopbackAddress() || ip.isSiteLocalAddress() || ip.isLinkLocalAddress()))
        {
            return;
        }
        long now = System.nanoTime();
        synchronized(lastDiagnostic)
        {
            Long last = lastDiagnostic.get(ip);
            if(last != null && now - last < TimeUnit.SECONDS.toNanos(1))
            {
                return;
            }
            if(last == null && lastDiagnostic.size() >= 4096)
            {
                return;
            }
            lastDiagnostic.put(ip, now);
        }
        socket.send(new DatagramPacket(UdpCodec.DIAG_PONG, UdpCodec.DIAG_PONG.length, source));
    }

    public void expireDiagnosticEntries()
    {
        long now = System.nanoTime();
        lastDiagnostic.entrySet().removeIf(entry -> now - entry.getValue() > TimeUnit.MINUTES.toNanos(1));
    }
}
