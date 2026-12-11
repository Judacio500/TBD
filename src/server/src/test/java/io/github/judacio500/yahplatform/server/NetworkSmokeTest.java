package io.github.judacio500.yahplatform.server;

import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.server.session.*;
import io.github.judacio500.yahplatform.server.network.*;
import io.github.judacio500.yahplatform.server.catalog.CatalogService;
import io.github.judacio500.yahplatform.server.config.ServerConfig;
import io.github.judacio500.yahplatform.server.persistence.InMemoryRepositories;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class NetworkSmokeTest
{
    private byte[] bind(UdpChannel channel, long seq)
    {
        ObjectNode payload = JsonUtils.object();
        payload.put("channel_id", channel.channelId.toString());
        payload.put("room_id", channel.roomId.toString());
        payload.put("seq", seq);
        return UdpCodec.encode(ProtocolCodec.message("udp_bind", null, payload), channel.key());
    }

    @Test void admissionAuthenticationReplayAndRevocation() throws Exception
    {
        UdpChannelRegistry registry = new UdpChannelRegistry();
        Session session = new Session(UUID.randomUUID(), UUID.randomUUID(), "test_player", "player");
        session.roomId = UUID.randomUUID();
        UdpChannel channel = registry.create(session, session.roomId);
        InetSocketAddress first = new InetSocketAddress(InetAddress.getLoopbackAddress(), 23456);
        InetSocketAddress second = new InetSocketAddress(InetAddress.getLoopbackAddress(), 23457);
        byte[] packet = bind(channel, 0);
        var decoded = UdpCodec.decode(packet, 0, packet.length);
        assertTrue(registry.authenticate(decoded, first).isEmpty());
        session.admitted = true;
        assertEquals(channel, registry.authenticate(decoded, first).orElseThrow());
        assertEquals(first, channel.endpoint);
        assertTrue(registry.authenticate(decoded, second).isEmpty());
        byte[] next = bind(channel, 1);
        assertEquals(channel, registry.authenticate(UdpCodec.decode(next, 0, next.length), second).orElseThrow());
        assertEquals(second, channel.endpoint);
        byte[] invalid = bind(channel, 2);
        invalid[0] ^= 1;
        assertTrue(registry.authenticate(UdpCodec.decode(invalid, 0, invalid.length), first).isEmpty());
        assertEquals(1, channel.lastReceived);
        registry.revoke(session);
        assertFalse(channel.active);
        assertTrue(registry.forSession(session).isEmpty());
    }

    @Test void udpBindAndDiagnosticOverLoopback() throws Exception
    {
        UdpChannelRegistry registry = new UdpChannelRegistry();
        Session session = new Session(UUID.randomUUID(), UUID.randomUUID(), "test_player", "player");
        session.roomId = UUID.randomUUID();
        UdpChannel channel = registry.create(session, session.roomId);
        session.admitted = true;
        try(DatagramSocket server = new DatagramSocket(0, InetAddress.getLoopbackAddress()); DatagramSocket client = new DatagramSocket(0, InetAddress.getLoopbackAddress()))
        {
            client.setSoTimeout(2000);
            UdpDispatcher dispatcher = new UdpDispatcher(null, registry, server);
            UdpServer receiver = new UdpServer(server, dispatcher);
            Thread worker = Thread.startVirtualThread(receiver::receiveLoop);
            try
            {
                InetSocketAddress destination = new InetSocketAddress(InetAddress.getLoopbackAddress(), server.getLocalPort());
                byte[] bytes = bind(channel, 0);
                client.send(new DatagramPacket(bytes, bytes.length, destination));
                byte[] buffer = new byte[1201];
                DatagramPacket response = new DatagramPacket(buffer, buffer.length);
                client.receive(response);
                var decoded = UdpCodec.decode(buffer, 0, response.getLength());
                assertTrue(decoded.authentic(channel.key()));
                assertEquals("udp_bound", decoded.message().type());
                assertEquals(channel.channelId.toString(), decoded.message().payload().path("channel_id").asText());
                client.send(new DatagramPacket(UdpCodec.DIAG_PING, UdpCodec.DIAG_PING.length, destination));
                response.setLength(buffer.length);
                client.receive(response);
                assertArrayEquals(UdpCodec.DIAG_PONG, Arrays.copyOf(buffer, response.getLength()));
            }
            finally
            {
                receiver.close();
                worker.join(2000);
            }
        }
    }

    @Test void framingErrorCodes() throws Exception
    {
        byte[] bytes = new byte[Ndjson.MAX_BYTES + 2];
        Arrays.fill(bytes, (byte)'a');
        assertEquals("FRAME_TOO_LARGE", assertThrows(Ndjson.FrameException.class, () -> Ndjson.read(new ByteArrayInputStream(bytes))).code);
        assertEquals("BAD_JSON", assertThrows(Ndjson.FrameException.class, () -> Ndjson.read(new ByteArrayInputStream(new byte[]{0}))).code);
    }

    @Test void publicTcpPingCatalogAndForbiddenOperation() throws Exception
    {
        int port;
        try(ServerSocket reserve = new ServerSocket(0)) { port = reserve.getLocalPort(); }
        ServerConfig config = new ServerConfig(UUID.randomUUID(), port, 0, 0, "239.192.0.10", 5003, "", 4, 2);
        InMemoryRepositories memory = new InMemoryRepositories();
        PublicDispatcher dispatcher = new PublicDispatcher(new CatalogService(memory), null);
        try(ExecutorService readers = Executors.newVirtualThreadPerTaskExecutor(); ExecutorService writers = Executors.newVirtualThreadPerTaskExecutor())
        {
            TcpServer server = new TcpServer(config, dispatcher, readers, writers);
            server.start();
            Thread acceptor = Thread.startVirtualThread(server::acceptLoop);
            try(Socket client = new Socket("127.0.0.1", port))
            {
                client.setSoTimeout(2000);
                var in = new BufferedInputStream(client.getInputStream());
                String[] requests = {"ping", "catalog_list", "login", "ping"};
                String[] responses = {"pong", "catalog", "error", "pong"};
                for(int i = 0; i < requests.length; i++)
                {
                    String id = "r" + i;
                    Ndjson.write(client.getOutputStream(), JsonUtils.encode(ProtocolCodec.message(requests[i], id, JsonUtils.object())));
                    ObjectNode result = JsonUtils.parseObject(Ndjson.read(in));
                    assertEquals(id, result.path("id").asText());
                    assertEquals(responses[i], result.path("type").asText());
                    if(i == 2) assertEquals("UNKNOWN_TYPE", result.path("payload").path("code").asText());
                }
            }
            finally
            {
                server.close();
                acceptor.join(2000);
            }
        }
    }
}
