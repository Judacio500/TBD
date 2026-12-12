package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.Objects;
import java.util.UUID;

/** C02 initialization. No UDP keys or network credentials cross this boundary. */
public record ViewConfig(UUID gameId, String gameVersion, UUID playerId, Snapshot snapshot)
{
    public ViewConfig
    {
        Objects.requireNonNull(gameId);
        Objects.requireNonNull(playerId);
        Objects.requireNonNull(snapshot);
        if(gameVersion == null || gameVersion.isBlank()) throw new IllegalArgumentException("Missing game version");
    }

    /** Accept the payload of room_joined, not its network envelope. */
    public static ViewConfig fromJoined(JsonNode joined)
    {
        JsonSupport.requireObject(joined, "room_joined");
        UUID room = JsonSupport.uuid(joined, "room_id");
        return new ViewConfig(JsonSupport.uuid(joined, "game_id"), JsonSupport.text(joined, "game_version"),
            JsonSupport.uuid(joined, "player_id"), new Snapshot(joined.get("snapshot"), room));
    }

    ObjectNode payload()
    {
        ObjectNode p = JsonSupport.object();
        p.put("game_id", gameId.toString());
        p.put("game_version", gameVersion);
        p.put("player_id", playerId.toString());
        p.set("snapshot", snapshot.toJson());
        return p;
    }
}
