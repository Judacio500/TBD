package io.github.judacio500.yahplatform.server.catalog;

import io.github.judacio500.yahplatform.server.persistence.CatalogRepository;
import io.github.judacio500.yahplatform.server.protocol.JsonUtils;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;
import java.util.*;
import com.fasterxml.jackson.databind.node.ObjectNode;

/* Public catalog, room creation lookup and manifest authorization. Never expose command or directory. */
public final class CatalogService
{
    private final CatalogRepository repository;

    public CatalogService(CatalogRepository repository)
    {
        this.repository = repository;
    }

    public List<GameDefinition> listPublished()
    {
        return repository.published();
    }

    public GameDefinition requirePublished(UUID gameId, String version)
    {
        Optional<GameDefinition> found = repository.findPublished(gameId, version);
    
        GameDefinition game = found.orElseThrow(() -> new ProtocolException(
                                                "GAME_UNAVAILABLE",
                                                null,
                                                "Requested game version is unavailable",
                                                false
                                                ));

        return game;
    }

   public ObjectNode summary(GameDefinition game)
    {
        ObjectNode result = JsonUtils.object();

        result.put("game_id", game.gameId().toString());
        result.put("name", game.name());
        result.put("game_version", game.version());
        result.put("description", game.description());
        result.put("max_players", game.maxPlayers());

        return result;
    }

    public ObjectNode manifest(UUID gameId, String version)
    {
        GameDefinition game = this.requirePublished(gameId, version);

        return game.manifest();
    }
}
