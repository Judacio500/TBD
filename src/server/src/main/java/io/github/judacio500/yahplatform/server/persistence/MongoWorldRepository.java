package io.github.judacio500.yahplatform.server.persistence;


import com.mongodb.MongoException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.Filters;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.judacio500.yahplatform.server.protocol.ProtocolException;
import org.bson.Document;
import java.util.*;

public final class MongoWorldRepository implements WorldRepository
{
    private final MongoCollection<Document> worlds;
    MongoWorldRepository(MongoCollection<Document> worlds) { this.worlds = worlds; }

    @Override public Optional<ObjectNode> findScene(UUID worldId)
    {
        try
        {
            Document world = worlds.find(Filters.eq("_id",worldId.toString())).first();
            if(world == null) return Optional.empty();
            return Optional.of(BsonJson.object(world.get("scene",Document.class)));
        }
        catch(MongoException | IllegalArgumentException e)
        {
            System.err.println("[MONGO] Scene lookup failed: " + e.getClass().getSimpleName());
            throw new ProtocolException("DB_ERROR",null,"World lookup failed",false);
        }
    }
}
