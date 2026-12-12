package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.function.Predicate;
import static org.junit.jupiter.api.Assertions.*;

/* Black-box C01 tests. No test accesses the C engine or its memory. */
@Timeout(25)
class RoomEngineTest
{
    private static final UUID P1 = UUID.fromString("00000000-0000-4000-8000-000000000011");
    private static final UUID P2 = UUID.fromString("00000000-0000-4000-8000-000000000012");

    private static Path executable(String name)
    {
        String ext = System.getProperty("os.name").toLowerCase().contains("win") ? ".exe" : "";
        String directory = System.getProperty("yah.c.dir", "src/sdk/c");
        Path path = Path.of(directory, "build", name + ext).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(path), "Build C first: " + path);
        return path;
    }

    private static RoomConfig config(String scene)
    {
        return new RoomConfig(UUID.randomUUID(), UUID.randomUUID(), "1.0.0", UUID.randomUUID(),
            60, 20, JsonSupport.parseObject(scene));
    }

    private static RoomConfig demo()
    {
        return config("{\"player\":{\"x\":0.0,\"y\":0.0,\"vx\":2.0,\"vy\":0.0,\"action\":\"move_2d\"}}");
    }

    private static Snapshot await(RoomEngine room, Predicate<Snapshot> predicate) throws InterruptedException
    {
        long end = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while(System.nanoTime() < end)
        {
            Snapshot s = room.getLatestSnapshot();
            if(s != null && predicate.test(s)) return s;
            assertTrue(room.isRunning(), room.getStderrTail());
            Thread.sleep(10);
        }
        fail("Expected snapshot was not published. " + room.getStderrTail());
        return null;
    }

    private static String entity(UUID player)
    {
        // Demo-specific convention, not a requirement of RoomEngine.
        return "player_" + player.toString().replace('-', '_');
    }

    private static float value(Snapshot snapshot, UUID player, String field)
    {
        return snapshot.world().get(entity(player)).get(field).asFloat();
    }

    @Test
    void nativeSimulationAndTwoPlayers() throws Exception
    {
        var errors = new LinkedBlockingQueue<EngineException>();
        try(var room = RoomEngine.start(executable("yah-sdk"), demo(), new RoomListener()
        {
            @Override public void onError(EngineException error) { errors.add(error); }
        }))
        {
            Snapshot initial = room.getInitialSnapshot();
            assertEquals(0, initial.tick());
            assertEquals(0, initial.seq());
            assertEquals(0.0f, initial.world().get("player").get("x").asFloat());
            Snapshot advanced = await(room, s -> s.tick() >= 6);
            float position = advanced.world().get("player").get("x").asFloat();
            assertEquals(advanced.tick() * (2.0f / 60.0f), position, 0.001f);
            Snapshot first = room.joinPlayer(P1);
            assertTrue(first.world().contains(entity(P1)));
            Snapshot joined = room.joinPlayer(P2);
            assertTrue(joined.world().contains(entity(P2)));
            assertTrue(joined.seq() > first.seq());
            // Nonfatal correlated error must leave the process usable.
            assertThrows(EngineException.class, () -> room.joinPlayer(P1));
            assertTrue(room.isRunning());
            float x1 = value(joined, P1, "x"), x2 = value(joined, P2, "x");
            assertTrue(room.sendInput(P1, 0, InputMode.STATE, JsonSupport.parseObject("{\"move_x\":1,\"move_y\":0}")));
            assertTrue(room.sendInput(P2, 0, InputMode.STATE, JsonSupport.parseObject("{\"move_x\":-1,\"move_y\":0}")));
            Snapshot moved = await(room, s -> s.world().contains(entity(P2)) &&
                value(s, P1, "x") > x1 + .1f && value(s, P2, "x") < x2 - .1f);
            Snapshot stopped = await(room, s -> s.tick() >= moved.tick() + 40 &&
                value(s, P1, "vx") == 0 && value(s, P2, "vx") == 0);
            assertTrue(stopped.seq() > moved.seq());
            room.leavePlayer(P1);
            await(room, s -> !s.world().contains(entity(P1)) && s.world().contains(entity(P2)));
            assertTrue(errors.isEmpty(), "Unexpected uncorrelated game error");
            room.shutdown();
            assertFalse(room.isRunning());
            assertFalse(ProcessHandle.of(room.pid()).map(ProcessHandle::isAlive).orElse(false));
        }
    }

    @Test
    void alternativeGame3dEventsAndProjection() throws Exception
    {
        var events = new LinkedBlockingQueue<ObjectNode>();
        var results = new LinkedBlockingQueue<ObjectNode>();
        var roomConfig = config("""
            {"player":{"x":0.0,"y":0.0,"z":0.0,"vx":0.0,"vy":0.0,"vz":0.0,
            "action":"move_3d","secret":42.0}}
            """);
        try(var room = RoomEngine.start(executable("yah-fixture"), roomConfig, new RoomListener()
        {
            @Override public void onGameEvent(ObjectNode event) { events.add(event); }
            @Override public void onGameOver(ObjectNode result) { results.add(result); }
        }))
        {
            assertFalse(room.getInitialSnapshot().world().get("player").contains("secret"));
            Snapshot joined = room.joinPlayer(P1);
            assertTrue(room.sendInput(P1, 0, InputMode.EVENT, JsonSupport.parseObject("{\"action\":\"move_z\"}")));
            ObjectNode event = events.poll(5, TimeUnit.SECONDS);
            assertNotNull(event);
            assertEquals("moved_z", event.get("name").asText());
            assertTrue(event.get("public").asBoolean());
            assertEquals(1, event.get("data").get("proof").asInt());
            ObjectNode result = results.poll(5, TimeUnit.SECONDS);
            assertNotNull(result);
            assertEquals(P1.toString(), result.get("results").get(0).get("player_id").asText());
            assertEquals(7, result.get("results").get(0).get("score").asInt());
            Snapshot later = await(room, s -> s.tick() > joined.tick() && s.world().get("player").get("z").asFloat() > 0);
            assertFalse(later.world().get("player").contains("secret"));
        }
    }

    @Test
    void processFailureDoesNotKillAnotherRoom() throws Exception
    {
        var failed = new LinkedBlockingQueue<EngineException>();
        try(var a = RoomEngine.start(executable("yah-sdk"), demo(), new RoomListener()
        {
            @Override public void onFailure(EngineException error) { failed.add(error); }
        }); var b = RoomEngine.start(executable("yah-sdk"), demo(), new RoomListener() {}))
        {
            long tick = b.getLatestSnapshot().tick();
            assertTrue(ProcessHandle.of(a.pid()).orElseThrow().destroyForcibly());
            assertNotNull(failed.poll(5, TimeUnit.SECONDS));
            assertFalse(a.isRunning());
            await(b, s -> s.tick() >= tick + 6);
            assertTrue(b.isRunning());
        }
    }
}
