package io.github.judacio500.yahplatform.server.persistence;


import com.mongodb.MongoException;
import com.mongodb.client.MongoCollection;
import com.mongodb.client.model.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.github.judacio500.yahplatform.server.protocol.*;
import io.github.judacio500.yahplatform.sdk.Snapshot;
import org.bson.Document;
import org.bson.conversions.Bson;
import java.util.*;

public final class MongoDocumentRepository implements DocumentRepository
{
    private final MongoCollection<Document> snapshots, events;
    MongoDocumentRepository(MongoCollection<Document> snapshots, MongoCollection<Document> events)
    {
        this.snapshots = snapshots;
        this.events = events;
    }

    @Override public void saveSnapshot(Snapshot snapshot)
    {
        Document row = new Document("_id",UUID.randomUUID().toString()).append("room_id",snapshot.roomId().toString()).append("seq",snapshot.seq()).append("tick",snapshot.tick()).append("world",BsonJson.document(JsonUtils.requireObject(snapshot.toJson().get("world"),"world"))).append("captured_at",new Date());
        insertOnce(snapshots,Filters.and(Filters.eq("room_id",snapshot.roomId().toString()),Filters.eq("seq",snapshot.seq())),row);
    }

    @Override public void saveEvent(UUID roomId, ObjectNode event)
    {
        String id = JsonUtils.uuid(event,"event_id").toString();
        Document row = new Document("_id",id).append("room_id",roomId.toString()).append("tick",JsonUtils.integer(event,"tick",0,JsonUtils.MAX_SEQ)).append("name",JsonUtils.text(event,"name")).append("data",BsonJson.document(JsonUtils.requireObject(event.get("data"),"data"))).append("public",JsonUtils.bool(event,"public")).append("created_at",new Date());
        insertOnce(events,Filters.eq("_id",id),row);
    }

    private void insertOnce(MongoCollection<Document> collection, Bson filter, Document row)
    {
        for(int attempt = 0; attempt < 2; attempt++)
        {
            try
            {
                collection.updateOne(filter,new Document("$setOnInsert",row),new UpdateOptions().upsert(true));
                return;
            }
            catch(MongoException e)
            {
                if(attempt == 1)
                {
                    System.err.println("[MONGO] Document write failed, code=" + e.getCode());
                    throw new ProtocolException("DB_ERROR",null,"Document write failed",false);
                }
            }
        }
    }
}
