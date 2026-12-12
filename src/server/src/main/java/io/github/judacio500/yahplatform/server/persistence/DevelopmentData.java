package io.github.judacio500.yahplatform.server.persistence;

import io.github.judacio500.yahplatform.server.catalog.GameDefinition;
import io.github.judacio500.yahplatform.server.protocol.JsonUtils;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.file.Path;
import java.util.*;

/* Explicit local test fixture. Not a published real game package; zero digest is a placeholder, never accepted by a production launcher. */
public final class DevelopmentData
{
    public static final UUID GAME_ID = UUID.fromString("00000000-0000-4000-8000-000000000002");
    public static final UUID WORLD_ID = UUID.fromString("00000000-0000-4000-8000-000000000003");
    private DevelopmentData() {}

    public static Repositories create(Path executable)
    {
        Path binary = executable.toAbsolutePath().normalize();
        ObjectNode manifest = JsonUtils.object();
        manifest.put("game_id", GAME_ID.toString());
        manifest.put("game_version", "1.0.0");
        manifest.put("protocol_version", 1);
        manifest.put("engine_version", "YAHAIRA-MVP-fixed");
        manifest.put("name", "Local 2D test fixture");
        manifest.put("max_players", 4);
        manifest.put("tick_rate", 60);
        manifest.put("snapshot_rate", 20);
        manifest.put("world_id", WORLD_ID.toString());
        manifest.put("input_schema_version", 1);
        manifest.put("client_entry", "client/game_client.exe");
        manifest.put("assets_dir", "client/assets");
        manifest.put("client_sha256", "0".repeat(64));
        GameDefinition game = new GameDefinition(GAME_ID, "1.0.0", "Local 2D test fixture", "Development only",
            WORLD_ID, 4, 60, 20, List.of(binary.toString()), binary.getParent(), manifest);
        InMemoryRepositories memory = new InMemoryRepositories();
        memory.seed(game, JsonUtils.parseObject("{\"player\":{\"x\":0.0,\"y\":0.0,\"vx\":0.0,\"vy\":0.0,\"action\":\"move_2d\"}}"));
        return memory.bundle();
    }
}
