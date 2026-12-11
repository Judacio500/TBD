package io.github.judacio500.yahplatform.server.protocol;

import io.github.judacio500.yahplatform.server.catalog.*;
import io.github.judacio500.yahplatform.server.room.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.ArrayNode;

import java.util.List;
import java.util.UUID;

public final class PublicDispatcher
{
    private final CatalogService catalog;
    private final RoomManager rooms;

    public PublicDispatcher(CatalogService catalog, RoomManager rooms)
    {
        this.catalog = catalog;
        this.rooms = rooms;
    }

    public boolean supports(String type)
    {
        return "ping".equals(type) || "catalog_list".equals(type) || "room_list".equals(type);
    }

    public ObjectNode dispatch(ProtocolMessage message)
    {
        switch (message.type()) 
        {
            case "ping":
                if(!message.payload().isEmpty())
                    throw new ProtocolException("INVALID_PAYLOAD", message.id(), "Expected empty payload", false);
                return ProtocolCodec.message("pong", message.id(), JsonUtils.object());

            case "catalog_list":
                if(!message.payload().isEmpty())
                    throw new ProtocolException("INVALID_PAYLOAD", message.id(), "Expected empty payload", false);
                List<GameDefinition> published = catalog.listPublished();

                ObjectNode payload_c = JsonUtils.object();
                ArrayNode games = payload_c.putArray("games");

                for(GameDefinition game : published)
                {
                    games.add(catalog.summary(game));
                }
                return ProtocolCodec.message("catalog", message.id(), payload_c);

            case "room_list":
                UUID gameId;
                try
                {
                    gameId = JsonUtils.uuid(message.payload(), "game_id");
                }
                catch(IllegalArgumentException e)
                {
                    throw new ProtocolException("INVALID_PAYLOAD", message.id(), "Invalid game_id", false);
                }

                List<Room> activeRooms = rooms.listRunning(gameId);

                ObjectNode payload_r = JsonUtils.object();
                ArrayNode result = payload_r.putArray("rooms");

                for(Room room : activeRooms)
                {
                    result.add(rooms.summary(room));
                }

                return ProtocolCodec.message("rooms", message.id(), payload_r);

            default:
                throw new ProtocolException("UNKNOWN_TYPE", message.id(), "Unsupported public operation", false);
        }
    }
}