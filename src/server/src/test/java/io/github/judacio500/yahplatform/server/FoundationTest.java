package io.github.judacio500.yahplatform.server;

import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.server.security.*;
import io.github.judacio500.yahplatform.server.persistence.*;
import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import static org.junit.jupiter.api.Assertions.*;

/* Foundation tests only. Service and network tests belong to the implementation stage. */
class FoundationTest
{
    @Test void framing() throws Exception
    {
        var input = new ByteArrayInputStream("{}\r\n{}\n".getBytes(StandardCharsets.UTF_8));
        assertEquals("{}", Ndjson.read(input));
        assertEquals("{}", Ndjson.read(input));
        assertNull(Ndjson.read(input));
        assertThrows(IOException.class, () -> Ndjson.read(new ByteArrayInputStream(new byte[]{123,125})));
        byte[] tooLarge = new byte[Ndjson.MAX_BYTES + 2];
        Arrays.fill(tooLarge, (byte)'a');
        assertThrows(IOException.class, () -> Ndjson.read(new ByteArrayInputStream(tooLarge)));
    }

    @Test void envelopeAndDuplicateKeys()
    {
        var msg = ProtocolCodec.decodeRequest("{\"version\":1,\"type\":\"ping\",\"id\":\"r1\",\"payload\":{}}");
        assertEquals("ping", msg.type());
        assertEquals("r1", msg.id());
        assertThrows(ProtocolException.class, () -> ProtocolCodec.decodeRequest("{\"version\":1,\"version\":1}"));
        assertThrows(ProtocolException.class, () -> ProtocolCodec.decodeRequest("{\"version\":2,\"type\":\"ping\",\"id\":\"r1\",\"payload\":{}}"));
    }

    @Test void udpAuthentication()
    {
        byte[] key = HmacUtils.newKey();
        byte[] bytes = UdpCodec.encode(ProtocolCodec.message("udp_bind", null, JsonUtils.object()), key);
        assertTrue(UdpCodec.decode(bytes, 0, bytes.length).authentic(key));
        bytes[0] ^= 1;
        assertFalse(UdpCodec.decode(bytes, 0, bytes.length).authentic(key));
        assertThrows(IllegalArgumentException.class, () -> UdpCodec.decode(new byte[1201], 0, 1201));
    }

    @Test void passwordInterop()
    {
        String stored = "pbkdf2_sha256$600000$000102030405060708090a0b0c0d0e0f$fa517e84cee125ceb954c74e7e6b8569a6c25073ae44f65008b273e3a9fc5acf";
        var credential = PasswordHasher.decode(stored);
        assertEquals(stored, PasswordHasher.encode(credential));
        assertTrue(PasswordHasher.verify("Prueba-ñ-🔑-2026".toCharArray(), credential));
        assertFalse(PasswordHasher.verify("wrong".toCharArray(), credential));
    }
}
