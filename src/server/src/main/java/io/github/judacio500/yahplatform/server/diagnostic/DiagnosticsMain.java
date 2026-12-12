package io.github.judacio500.yahplatform.server.diagnostic;

import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.sdk.RoomDiscovery;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.TimeUnit;

/** Independent LAN diagnostic process; does not start the game server or require credentials. */
public final class DiagnosticsMain
{
    private DiagnosticsMain() {}

    public static void main(String[] args) throws Exception
    {
        String host = args.length > 0 ? args[0] : "127.0.0.1";
        String command = args.length > 1 ? args[1] : "all";
        switch(command)
        {
            case "ping": tcp(host, "ping", JsonUtils.object()); break;
            case "catalog": tcp(host, "catalog_list", JsonUtils.object()); break;
            case "rooms":
            {
                if(args.length < 3) throw new IllegalArgumentException("rooms requires game UUID");
                ObjectNode payload = JsonUtils.object();
                payload.put("game_id", UUID.fromString(args[2]).toString());
                tcp(host, "room_list", payload);
                break;
            }
            case "udp": udp(host); break;
            case "multicast": multicast(args.length > 2 ? args[2] : System.getenv("YAH_MULTICAST_INTERFACE")); break;
            case "all":
            {
                attempt(() -> tcp(host, "ping", JsonUtils.object()));
                attempt(() -> tcp(host, "catalog_list", JsonUtils.object()));
                attempt(() -> udp(host));
                attempt(() -> multicast(System.getenv("YAH_MULTICAST_INTERFACE")));
                break;
            }
            default: throw new IllegalArgumentException("Use <host> [ping|catalog|rooms <game_id>|udp|multicast [interface]|all]");
        }
    }

    private static void tcp(String host, String type, ObjectNode payload) throws IOException
    {
        try(Socket socket = new Socket())
        {
            socket.connect(new InetSocketAddress(host, 5001), 3000);
            socket.setSoTimeout(5000);
            String id = UUID.randomUUID().toString();
            long start = System.nanoTime();
            Ndjson.write(socket.getOutputStream(), JsonUtils.encode(ProtocolCodec.message(type, id, payload)));
            String frame = Ndjson.read(new BufferedInputStream(socket.getInputStream()));
            if(frame == null) throw new EOFException("Server closed before response");
            ObjectNode response = JsonUtils.parseObject(frame);
            if(!id.equals(response.path("id").asText())) throw new IOException("Wrong response ID");
            System.out.printf("TCP %s RTT %.2f ms%n%s%n", type, elapsed(start), response.toPrettyString());
        }
    }

    private static void udp(String host) throws IOException
    {
        try(DatagramSocket socket = new DatagramSocket())
        {
            socket.connect(new InetSocketAddress(host, 5002));
            socket.setSoTimeout(3000);
            long start = System.nanoTime();
            socket.send(new DatagramPacket(UdpCodec.DIAG_PING, UdpCodec.DIAG_PING.length));
            byte[] buffer = new byte[UdpCodec.MAX_DATAGRAM + 1];
            DatagramPacket packet = new DatagramPacket(buffer, buffer.length);
            socket.receive(packet);
            if(packet.getLength() != UdpCodec.DIAG_PONG.length || !Arrays.equals(buffer, 0, packet.getLength(), UdpCodec.DIAG_PONG, 0, UdpCodec.DIAG_PONG.length)) throw new IOException("Invalid diagnostic reply");
            System.out.printf("UDP RTT %.2f ms%n", elapsed(start));
        }
    }

    private static void multicast(String interfaceName) throws IOException
    {
        try(RoomDiscovery discovery = new RoomDiscovery(interfaceName))
        {
            long start = System.nanoTime();
            while(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(7))
            {
                discovery.receive().ifPresent(announcement -> System.out.println("MULTICAST " + announcement));
            }
            System.out.println("Current advertised rooms: " + discovery.snapshot().size());
        }
    }

    private static double elapsed(long start)
    {
        return (System.nanoTime() - start) / 1_000_000.0;
    }

    @FunctionalInterface
    private interface Probe { void run() throws Exception; }

    private static void attempt(Probe probe)
    {
        try { probe.run(); }
        catch(Exception e) { System.err.println("Diagnostic failed: " + e.getMessage()); }
    }
}
