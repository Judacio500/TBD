package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.charset.*;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** C05 discovery only. Announcements are untrusted hints; verify them through TCP/TLS. */
public final class RoomDiscovery implements AutoCloseable
{
    public static final String GROUP = "239.192.0.10";
    public static final int PORT = 5003;
    public static final int MAX_DATAGRAM = 1200;
    private static final long EXPIRY = TimeUnit.SECONDS.toNanos(6);
    private static final int MAX_ROOMS = 4096;

    public record Announcement(UUID serverId, UUID roomId, UUID gameId, String gameVersion, int players, int maxPlayers, long seq, InetAddress source) {}
    private record Key(UUID serverId, UUID roomId) {}
    private record Entry(Announcement value, long received) {}

    private final MulticastSocket socket;
    private final InetSocketAddress group;
    private final NetworkInterface network;
    private final Map<Key, Entry> rooms = new HashMap<>();
    private final byte[] buffer = new byte[MAX_DATAGRAM + 1];
    private final DatagramPacket packet = new DatagramPacket(buffer, buffer.length);

    public RoomDiscovery(String interfaceName) throws IOException
    {
        this(GROUP, PORT, interfaceName);
    }

    public RoomDiscovery(String address, int port, String interfaceName) throws IOException
    {
        InetAddress ip = InetAddress.getByName(address);
        if(!(ip instanceof Inet4Address) || !ip.isMulticastAddress()) throw new IOException("Invalid IPv4 multicast group");
        group = new InetSocketAddress(ip, port);
        network = selectInterface(interfaceName);
        MulticastSocket receiver = new MulticastSocket(null);
        try
        {
            receiver.setReuseAddress(true);
            receiver.bind(new InetSocketAddress(port));
            receiver.setNetworkInterface(network);
            receiver.joinGroup(group, network);
            receiver.setSoTimeout(1000);
            socket = receiver;
        }
        catch(IOException | RuntimeException e)
        {
            receiver.close();
            throw e;
        }
    }

    public static NetworkInterface selectInterface(String interfaceName) throws SocketException
    {
        if(interfaceName != null && !interfaceName.isBlank())
        {
            NetworkInterface selected = NetworkInterface.getByName(interfaceName);
            if(selected == null || !usable(selected)) throw new SocketException("No usable IPv4 multicast interface: " + interfaceName);
            return selected;
        }
        NetworkInterface fallback = null;
        for(NetworkInterface candidate : Collections.list(NetworkInterface.getNetworkInterfaces()))
        {
            if(usable(candidate))
            {
                if(!candidate.isLoopback()) return candidate;
                fallback = candidate;
            }
        }
        if(fallback != null) return fallback;
        throw new SocketException("No usable IPv4 multicast interface");
    }

    private static boolean usable(NetworkInterface network) throws SocketException
    {
        return network.isUp() && network.supportsMulticast() && Collections.list(network.getInetAddresses()).stream().anyMatch(address -> address instanceof Inet4Address);
    }

    /** Call from one receiving worker; returns empty on timeout, malformed or stale packets. */
    public Optional<Announcement> receive() throws IOException
    {
        packet.setLength(buffer.length);
        try
        {
            socket.receive(packet);
        }
        catch(SocketTimeoutException e)
        {
            expire();
            return Optional.empty();
        }
        if(packet.getLength() > MAX_DATAGRAM || packet.getLength() == 0) return Optional.empty();
        try
        {
            for(int i = packet.getOffset(); i < packet.getOffset() + packet.getLength(); i++)
            {
                if(buffer[i] == 0 || buffer[i] == '\r' || buffer[i] == '\n') return Optional.empty();
            }
            String text = StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(buffer, packet.getOffset(), packet.getLength())).toString();
            ObjectNode root = JsonSupport.parseObject(text);
            if(root.has("id") || JsonSupport.integer(root, "version", 1, 1) != 1 || !"room_announce".equals(JsonSupport.text(root, "type"))) return Optional.empty();
            ObjectNode payload = JsonSupport.requireObject(root.get("payload"), "payload");
            if(!"running".equals(JsonSupport.text(payload, "status"))) return Optional.empty();
            UUID serverId = JsonSupport.uuid(payload, "server_id");
            UUID roomId = JsonSupport.uuid(payload, "room_id");
            UUID gameId = JsonSupport.uuid(payload, "game_id");
            String version = JsonSupport.text(payload, "game_version");
            int max = (int)JsonSupport.integer(payload, "max_players", 1, Integer.MAX_VALUE);
            int players = (int)JsonSupport.integer(payload, "players", 0, max);
            long seq = JsonSupport.integer(payload, "seq", 0, JsonSupport.MAX_SEQ);
            Announcement announcement = new Announcement(serverId, roomId, gameId, version, players, max, seq, packet.getAddress());
            return remember(announcement);
        }
        catch(IllegalArgumentException | CharacterCodingException e)
        {
            return Optional.empty();
        }
    }

    private synchronized Optional<Announcement> remember(Announcement announcement)
    {
        expire();
        Key key = new Key(announcement.serverId(), announcement.roomId());
        Entry old = rooms.get(key);
        if(old != null && announcement.seq() <= old.value().seq()) return Optional.empty();
        if(old == null && rooms.size() >= MAX_ROOMS) return Optional.empty();
        rooms.put(key, new Entry(announcement, System.nanoTime()));
        return Optional.of(announcement);
    }

    public synchronized void expire()
    {
        long now = System.nanoTime();
        rooms.entrySet().removeIf(entry -> now - entry.getValue().received() >= EXPIRY);
    }

    public synchronized List<Announcement> snapshot()
    {
        expire();
        return rooms.values().stream().map(Entry::value).toList();
    }

    @Override
    public void close()
    {
        try { socket.leaveGroup(group, network); }
        catch(IOException ignored) {}
        finally { socket.close(); }
    }
}
