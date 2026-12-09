package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.DoubleNode;
import java.util.HashSet;
import java.util.Objects;
import java.util.UUID;

/** C01 init data. Scene is conventional engine JSON, NOT a typed snapshot. */
public record RoomConfig(UUID roomId, UUID gameId, String gameVersion, UUID worldId,
                         int tickRate, int snapshotRate, ObjectNode scene)
{
    public RoomConfig
    {
        Objects.requireNonNull(roomId);
        Objects.requireNonNull(gameId);
        Objects.requireNonNull(worldId);
        Objects.requireNonNull(gameVersion);
        Objects.requireNonNull(scene);
        if(!gameVersion.matches("(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)\\.(0|[1-9][0-9]*)(?:-[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?(?:\\+[0-9A-Za-z-]+(?:\\.[0-9A-Za-z-]+)*)?") ||
           tickRate < 1 || tickRate > 120 || snapshotRate < 1 || snapshotRate > 60 || snapshotRate > tickRate)
        {
            throw new IllegalArgumentException("Invalid version or simulation rates");
        }
        JsonSupport.validateTree(scene, 0);
        validateScene(scene, 1);
        scene = (ObjectNode) normalizeScene(scene);
    }

    @Override
    public ObjectNode scene()
    {
        return scene.deepCopy();
    }

    ObjectNode payload()
    {
        ObjectNode p = JsonSupport.object();
        p.put("room_id", roomId.toString());
        p.put("game_id", gameId.toString());
        p.put("game_version", gameVersion);
        p.put("world_id", worldId.toString());
        p.put("tick_rate", tickRate);
        p.put("snapshot_rate", snapshotRate);
        p.set("scene", scene);
        return p;
    }

    /* A DecimalNode with scale zero could print as an integer. Force all
     * floating nodes to a DoubleNode so the C lexical parser sees a decimal
     * or exponent. The engine stores float32, not arbitrary precision decimals. */
    private static JsonNode normalizeScene(JsonNode node)
    {
        if(node.isObject())
        {
            ObjectNode result = JsonSupport.object();
            node.fields().forEachRemaining(field -> result.set(field.getKey(), normalizeScene(field.getValue())));
            return result;
        }
        if(node.isArray())
        {
            ArrayNode result = JsonSupport.object().arrayNode();
            for(JsonNode item : node)
            {
                result.add(normalizeScene(item));
            }
            return result;
        }
        return node.isFloatingPointNumber() ? DoubleNode.valueOf(node.doubleValue()) : node.deepCopy();
    }

    private static void validateScene(JsonNode node, int depth)
    {
        if(depth > 64)
        {
            throw new IllegalArgumentException("Scene nesting exceeds 64");
        }
        if(node.isObject())
        {
            HashSet<Long> keys = new HashSet<>();
            node.fields().forEachRemaining(field ->
            {
                if(!keys.add(YahNode.hash(field.getKey())))
                {
                    throw new IllegalArgumentException("Hash collision in scene");
                }
                validateScene(field.getValue(), depth + 1);
            });
        }
        else if(node.isArray())
        {
            for(JsonNode child : node)
            {
                validateScene(child, depth + 1);
            }
        }
        else if(node.isIntegralNumber() && !node.canConvertToInt() ||
                node.isFloatingPointNumber() && !Float.isFinite(node.floatValue()))
        {
            throw new IllegalArgumentException("Scene number outside engine range");
        }
    }
}
