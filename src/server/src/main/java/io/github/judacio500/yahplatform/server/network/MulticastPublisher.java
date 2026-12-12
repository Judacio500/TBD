package io.github.judacio500.yahplatform.server.network;

import io.github.judacio500.yahplatform.server.config.ServerConfig;
import io.github.judacio500.yahplatform.server.room.*;
import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.sdk.RoomDiscovery;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.*;
import java.io.IOException;
import java.util.concurrent.atomic.AtomicLong;

public final class MulticastPublisher
{
    private final ServerConfig config;
    private final RoomManager rooms;
    private final AtomicLong sequence = new AtomicLong();
    private volatile MulticastSocket socket;
    private InetAddress group;

    public MulticastPublisher(ServerConfig config, RoomManager rooms)
    {
        this.config = config;
        this.rooms = rooms;
    }

    public synchronized void start() throws IOException
    {
        if(socket != null) throw new IllegalStateException("Multicast already started");
        group = InetAddress.getByName(config.multicastGroup());
        if(!(group instanceof Inet4Address) || !group.isMulticastAddress()) throw new IOException("Invalid IPv4 multicast group");
        NetworkInterface network = RoomDiscovery.selectInterface(config.multicastInterface());
        MulticastSocket sender = new MulticastSocket();
        try
        {
            sender.setNetworkInterface(network);
            sender.setTimeToLive(1);
            socket = sender;
        }
        catch(IOException | RuntimeException e)
        {
            sender.close();
            throw e;
        }
    }

    public void announce()
    {
        MulticastSocket sender = socket;
        if(sender == null || sender.isClosed()) return;
        for(Room room : rooms.listRunning())
        {
            if(room.status != RoomStatus.RUNNING || room.gameOver) continue;
            try
            {
                long seq = sequence.getAndIncrement();
                if(seq > JsonUtils.MAX_SEQ) return;
                ObjectNode payload = rooms.summary(room);
                if(!"running".equals(payload.path("status").asText())) continue;
                payload.put("server_id", config.serverId().toString());
                payload.put("seq", seq);
                byte[] bytes = JsonUtils.encode(ProtocolCodec.message("room_announce", null, payload));
                if(bytes.length <= UdpCodec.MAX_DATAGRAM)
                {
                    sender.send(new DatagramPacket(bytes, bytes.length, group, config.multicastPort()));
                }
            }
            catch(IOException | RuntimeException e)
            {
                if(!sender.isClosed()) System.err.println("[MULTICAST] Announcement failed: " + e.getClass().getSimpleName());
            }
        }
    }

    public synchronized void close()
    {
        if(socket != null)
        {
            socket.close();
            socket = null;
        }
    }
}
