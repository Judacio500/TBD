package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;

/** Immutable public state of a completed simulation step. */
public final class Snapshot
{
    private final UUID roomId;
    private final long seq, tick;
    private final ObjectNode payload;

    Snapshot(JsonNode value, UUID expectedRoom)
    {
        payload = JsonSupport.requireObject(value, "snapshot").deepCopy();
        roomId = JsonSupport.uuid(payload, "room_id");
        if(!roomId.equals(expectedRoom))
        {
            throw new IllegalArgumentException("Snapshot belongs to another room");
        }
        seq = JsonSupport.integer(payload, "seq", 0, JsonSupport.MAX_SEQ);
        tick = JsonSupport.integer(payload, "tick", 0, JsonSupport.MAX_SEQ);
        YahNode.validate(payload.get("world"), 1, false);
        if(!world().type().equals("dict"))
        {
            throw new IllegalArgumentException("World root is not a dictionary");
        }
    }

    public UUID roomId() { return roomId; }
    public long seq() { return seq; }
    public long tick() { return tick; }
    public YahNode world() { return new YahNode(payload.get("world")); }
    public ObjectNode toJson() { return payload.deepCopy(); }
}
