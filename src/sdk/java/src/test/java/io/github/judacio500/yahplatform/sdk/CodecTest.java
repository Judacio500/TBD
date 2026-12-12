package io.github.judacio500.yahplatform.sdk;

import org.junit.jupiter.api.Test;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import static org.junit.jupiter.api.Assertions.*;

class CodecTest
{
    @Test
    void framing() throws Exception
    {
        byte[] data = "{}\r\n{\"x\":1}\n".getBytes(StandardCharsets.UTF_8);
        var in = new ByteArrayInputStream(data);
        assertEquals("{}", Ndjson.read(in));
        assertEquals("{\"x\":1}", Ndjson.read(in));
        assertNull(Ndjson.read(in));
        assertThrows(EOFException.class, () -> Ndjson.read(new ByteArrayInputStream(new byte[]{'{'})));
        assertThrows(IOException.class, () -> Ndjson.read(new ByteArrayInputStream(new byte[]{0, 10})));
        assertThrows(IOException.class, () -> Ndjson.read(new ByteArrayInputStream(new byte[]{(byte)0xff, 10})));
        byte[] excessive = new byte[Ndjson.MAX_BYTES + 2];
        java.util.Arrays.fill(excessive, (byte)'a');
        excessive[excessive.length - 1] = 10;
        assertThrows(IOException.class, () -> Ndjson.read(new ByteArrayInputStream(excessive)));
        var out = new ByteArrayOutputStream();
        Ndjson.write(out, "{}".getBytes(StandardCharsets.UTF_8));
        assertEquals("{}\n", out.toString(StandardCharsets.UTF_8));
    }

    @Test
    void hashesAndTypedWorld()
    {
        assertEquals(748274432L, YahNode.hash("player"));
        assertEquals(4245442695L, YahNode.hash("x"));
        assertEquals(1296684707L, YahNode.hash("vx"));
        assertEquals(3294899967L, YahNode.hash("action"));
        assertEquals(213696455L, YahNode.hash("move_2d"));
        var tree = JsonSupport.parseObject("""
            {"room_id":"00000000-0000-4000-8000-000000000001","seq":0,"tick":0,
             "world":{"type":"dict","value":[{"key":748274432,"type":"dict","value":[
               {"key":4245442695,"type":"float","value":0},
               {"key":3294899967,"type":"hash","value":213696455}]}]}}
            """);
        Snapshot s = new Snapshot(tree, UUID.fromString("00000000-0000-4000-8000-000000000001"));
        assertEquals(0.0f, s.world().get("player").get("x").asFloat());
        assertEquals(YahNode.hash("move_2d"), s.world().get("player").get("action").asHash());
        s.toJson().remove("world");
        assertTrue(s.world().contains("player"));
        assertThrows(IllegalArgumentException.class, () -> new Snapshot(tree, UUID.randomUUID()));
    }

    @Test
    void invalidJsonAndTypedNodes()
    {
        assertThrows(IllegalArgumentException.class, () -> JsonSupport.parseObject("{\"x\":1,\"x\":2}"));
        assertThrows(IllegalArgumentException.class, () -> JsonSupport.parseObject("{} {}"));
        assertThrows(IllegalArgumentException.class, () -> JsonSupport.parseObject("{\"x\":\"\\u0000\"}"));
        assertThrows(IllegalArgumentException.class, () -> YahNode.validate(JsonSupport.parseObject("""
            {"type":"dict","value":[{"key":1,"type":"int","value":0},
            {"key":1,"type":"hash","value":2}]}
            """), 1, false));
        var scene = JsonSupport.parseObject("{\"player\":{\"x\":0.0,\"vx\":2e0,\"hp\":3}}");
        var config = new RoomConfig(UUID.randomUUID(), UUID.randomUUID(), "1.0.0", UUID.randomUUID(), 60, 20, scene);
        String text = new String(JsonSupport.encode(config.payload()), StandardCharsets.UTF_8);
        assertTrue(text.contains("\"x\":0.0"));
        assertTrue(text.contains("\"vx\":2.0"));
        assertTrue(text.contains("\"hp\":3"));
        scene.removeAll();
        assertTrue(config.scene().has("player"));
    }
}
