package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import java.nio.file.*;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

@Timeout(20)
class ViewProcessTest
{
    private static final UUID ROOM = UUID.fromString("00000000-0000-4000-8000-000000000001");
    private static final UUID GAME = UUID.fromString("00000000-0000-4000-8000-000000000002");
    private static final UUID PLAYER = UUID.fromString("00000000-0000-4000-8000-000000000003");

    private static ObjectNode snapshot(int seq, float x)
    {
        ObjectNode p = JsonSupport.object().put("room_id", ROOM.toString()).put("seq", seq).put("tick", seq);
        p.set("world", JsonSupport.parseObject("{\"type\":\"dict\",\"value\":[{\"key\":4245442695,\"type\":\"float\",\"value\":"+x+"}]}"));
        return p;
    }

    @Test void nativeViewRoundTrip() throws Exception
    {
        String ext = System.getProperty("os.name").toLowerCase().contains("win") ? ".exe" : "";
        Path exe = Path.of(System.getProperty("yah.c.dir", "src/sdk/c"), "build", "view-fixture"+ext).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(exe), "Build first: make -f Makefile.view check");
        ObjectNode joined = JsonSupport.object().put("room_id",ROOM.toString()).put("game_id",GAME.toString())
            .put("game_version","1.0.0").put("player_id",PLAYER.toString());
        joined.set("snapshot",snapshot(0,0));
        ViewConfig config = ViewConfig.fromJoined(joined);
        try(ViewProcess view = ViewProcess.start(exe,exe.getParent(),config))
        {
            assertTrue(view.isRunning());
            assertTrue(view.publishSnapshot(snapshot(2,2)));
            assertFalse(view.publishSnapshot(snapshot(1,999)));
            assertTrue(view.publishEvent("game_event",JsonSupport.parseObject("{\"event_id\":\""+GAME+"\",\"tick\":2,\"name\":\"test\",\"data\":{},\"public\":true}")));
            long end = System.nanoTime()+TimeUnit.SECONDS.toNanos(5);
            ViewProcess.Input state = null,event = null;
            while(System.nanoTime()<end)
            {
                if(state == null) state = view.pollState();
                if(event == null) event = view.pollEvent();
                if(state != null && event != null && view.getStderrTail().contains("VIEW_FIXTURE_OK")) break;
                assertTrue(view.isRunning(),view.getStderrTail());
                Thread.sleep(10);
            }
            assertNotNull(state); assertNotNull(event);
            assertEquals(InputMode.STATE,state.mode()); assertEquals(InputMode.EVENT,event.mode());
            assertEquals(1,state.controls().get("move_x").intValue());
            assertTrue(view.getStderrTail().contains("VIEW_FIXTURE_OK"));
            view.close();
            assertFalse(view.isAlive()); assertFalse(view.hasFailed());
        }
    }
}
