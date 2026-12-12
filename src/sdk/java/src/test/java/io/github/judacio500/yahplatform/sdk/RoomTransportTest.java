package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class RoomTransportTest
{
    private static RoomEngine start(RoomListener listener, String mode) throws Exception
    {
        String ext = System.getProperty("os.name").toLowerCase().contains("win") ? ".exe" : "";
        String java = Path.of(System.getProperty("java.home"), "bin", "java" + ext).toString();
        String cp = Path.of(MockChild.class.getProtectionDomain().getCodeSource().getLocation().toURI()).toString();
        RoomConfig config = new RoomConfig(UUID.randomUUID(), UUID.randomUUID(), "1.0.0",
            UUID.randomUUID(), 60, 20, JsonSupport.object());
        return RoomEngine.start(List.of(java, "-cp", cp, MockChild.class.getName(), mode), null, config, listener);
    }

    @Test
    void staleSnapshotCannotReplaceCurrentState() throws Exception
    {
        var events = new LinkedBlockingQueue<ObjectNode>();
        try(var room = start(new RoomListener()
        {
            @Override public void onGameEvent(ObjectNode event) { events.add(event); }
        }, "normal"))
        {
            assertNotNull(events.poll(5, TimeUnit.SECONDS));
            assertEquals(0L, room.getInitialSnapshot().seq());
            assertEquals(5L, room.getLatestSnapshot().seq());
            assertTrue(room.isRunning());
        }
    }

    @Test
    void malformedChildOutputFailsRoom() throws Exception
    {
        var failures = new LinkedBlockingQueue<EngineException>();
        try(var room = start(new RoomListener()
        {
            @Override public void onFailure(EngineException failure) { failures.add(failure); }
        }, "malformed"))
        {
            assertTrue(room.sendInput(UUID.randomUUID(), 0, InputMode.EVENT, JsonSupport.object()));
            EngineException error = failures.poll(5, TimeUnit.SECONDS);
            assertNotNull(error);
            assertTrue(error.fatal());
            assertFalse(room.isRunning());
        }
    }
}
