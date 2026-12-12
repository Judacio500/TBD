package io.github.judacio500.yahplatform.server.protocol;

import io.github.judacio500.yahplatform.server.network.ConnectionContext;
import io.github.judacio500.yahplatform.server.catalog.CatalogService;
import io.github.judacio500.yahplatform.server.room.*;
import io.github.judacio500.yahplatform.server.session.*;
import io.github.judacio500.yahplatform.server.config.ServerConfig;
import io.github.judacio500.yahplatform.server.security.HmacUtils;
import io.github.judacio500.yahplatform.sdk.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.UUID;
import java.util.function.Supplier;

public final class ControlDispatcher
{
    private final PublicDispatcher publicDispatcher;
    private final AuthService auth;
    private final SessionManager sessions;
    private final RoomManager rooms;
    private final CatalogService catalog;
    private final ServerConfig config;

    public ControlDispatcher(PublicDispatcher publicDispatcher, AuthService auth, SessionManager sessions, RoomManager rooms, CatalogService catalog, ServerConfig config)
    {
        this.publicDispatcher = publicDispatcher;
        this.auth = auth;
        this.sessions = sessions;
        this.rooms = rooms;
        this.catalog = catalog;
        this.config = config;
    }

    private void requireEmpty(ProtocolMessage message)
    {
        if(!message.payload().isEmpty())
        {
            throw new ProtocolException("INVALID_PAYLOAD", message.id(), "Expected empty payload", false);
        }
    }

    private void send(ConnectionContext context, ObjectNode response)
    {
        if(!context.writer.send(response))
        {
            throw new ProtocolException("TIMEOUT", null, "Response queue unavailable", true);
        }
    }

    private void reply(ConnectionContext context, ProtocolMessage request, String type, ObjectNode payload)
    {
        send(context, ProtocolCodec.message(type, request.id(), payload));
    }

    public void dispatch(ConnectionContext context, ProtocolMessage message)
    {
        if(!context.secure || context.closing)
        {
            throw new ProtocolException("FORBIDDEN", message.id(), "Active secure connection required", true);
        }
        if(publicDispatcher.supports(message.type()))
        {
            send(context, publicDispatcher.dispatch(message));
            return;
        }

        ObjectNode payload = message.payload();

        switch(message.type())
        {
            case "register":
            {
                String username = readField(message, () -> JsonUtils.text(payload, "username"));
                String password = readField(message, () -> JsonUtils.text(payload, "password"));

                UUID playerId = auth.register(username, password);

                ObjectNode response = JsonUtils.object();
                response.put("player_id", playerId.toString());

                reply(context, message, "registered", response);

                return;
            }

            case "login":
            {
                String username = readField(message, () -> JsonUtils.text(payload, "username"));
                String password = readField(message, () -> JsonUtils.text(payload, "password"));

                Session session = auth.login(context, username, password);

                ObjectNode response = JsonUtils.object();
                response.put("player_id", session.playerId.toString());
                response.put("username", session.username);
                response.put("role", session.role);

                reply(context, message, "authenticated", response);

                return;
            }

            case "logout":
            {
                requireEmpty(message);
                sessions.require(context);

                try
                {
                    disconnect(context);
                }
                catch(RuntimeException e)
                {
                    throw new ProtocolException("DB_ERROR", message.id(), "Session cleanup failed", true);
                }

                reply(context, message, "logged_out", JsonUtils.object());

                context.writer.finish();

                return;
            }

            case "game_manifest":
            {
                sessions.require(context);

                UUID gameId = readField(message, () -> JsonUtils.uuid(payload, "game_id"));
                String version = readField(message, () -> JsonUtils.text(payload, "game_version"));

                ObjectNode manifest = catalog.manifest(gameId, version);

                ObjectNode response = JsonUtils.object();
                response.set("manifest", manifest);

                reply(context, message, "manifest", response);

                return;
            }

            case "create_room":
            {
                Session session = sessions.require(context);

                UUID gameId = readField(message, () -> JsonUtils.uuid(payload, "game_id"));
                String version = readField(message, () -> JsonUtils.text(payload, "game_version"));

                JoinResult result = rooms.createRoom(session, gameId, version);

                replyJoined(context, message, session, result);

                return;
            }

            case "join_room":
            {
                Session session = sessions.require(context);

                UUID roomId = readField(message, () -> JsonUtils.uuid(payload, "room_id"));

                JoinResult result = rooms.joinRoom(session, roomId);

                replyJoined(context, message, session, result);

                return;
            }

            case "leave_room":
            {
                Session session = sessions.require(context);

                UUID roomId = readField(message, () -> JsonUtils.uuid(payload, "room_id"));
                
                rooms.leaveRoom(session, roomId);

                ObjectNode response = JsonUtils.object();

                response.put("room_id", roomId.toString());
                reply(context, message, "room_left", response);

                return;
            }

            case "input_event":
            {
                Session session = sessions.require(context);

                UUID roomId = readField(message, () -> JsonUtils.uuid(payload, "room_id"));
                long inputSeq = readField(message, () -> JsonUtils.integer(payload, "input_seq", 0, JsonUtils.MAX_SEQ));
                ObjectNode controls = readField(message, () -> JsonUtils.requireObject(payload.get("controls"), "controls"));

                boolean accepted = rooms.sendInput(session, roomId, inputSeq, InputMode.EVENT, controls);

                if(!accepted)
                {
                    throw new ProtocolException("TIMEOUT", message.id(), "Input queue unavailable", false);
                }

                ObjectNode response = JsonUtils.object();

                response.put("input_seq", inputSeq);

                reply(context, message, "input_accepted", response);

                return;
            }

            case "resync":
            {
                Session session = sessions.require(context);

                UUID roomId = readField(message, () -> JsonUtils.uuid(payload, "room_id"));

                Snapshot snapshot = rooms.resync(session, roomId);
                ObjectNode response = snapshot.toJson();

                reply(context, message, "snapshot_full", response);

                return;
            }

            default:
            {
                throw new ProtocolException("UNKNOWN_TYPE", message.id(), "Unsupported control operation", false);
            }
        }
    }

    public ObjectNode joinedPayload(JoinResult result)
    {
        Room room = result.room();
        Snapshot snapshot = result.snapshot();
        UdpChannel channel = result.channel();

        ObjectNode payload = JsonUtils.object();

        payload.put("room_id", room.roomId.toString());
        payload.put("game_id", room.game.gameId().toString());
        payload.put("game_version", room.game.version());
        payload.put("player_id", channel.session.playerId.toString());
        payload.set("snapshot", snapshot.toJson());

        ObjectNode udp = JsonUtils.object();

        udp.put("channel_id",channel.channelId.toString());
        udp.put("key",HmacUtils.hex(channel.key()));
        udp.put("port", config.udpPort());
        payload.set("udp", udp);

        return payload;
    }

    public void disconnect(ConnectionContext context)
    {
        sessions.invalidate(context);
        Session session = context.session;

        try
        {
            if(session != null)
            {
                rooms.disconnect(session);
            }
        }
        finally
        {
            sessions.close(context);
        }
    }

    private void replyJoined(ConnectionContext context, ProtocolMessage message, Session session, JoinResult result)
    {
        try
        {
            ObjectNode response = ProtocolCodec.message("room_joined", message.id(), joinedPayload(result));
            rooms.confirmAdmission(session, result, () -> context.writer.send(response));
        }
        catch(RuntimeException e)
        {
            throw new ProtocolException("ROOM_CONFLICT", message.id(), "Admission could not be confirmed", true);
        }
    }

    private <T> T readField(ProtocolMessage message, Supplier<T> reader)
    {
        try
        {
            return reader.get();
        }
        catch(IllegalArgumentException e)
        {
            throw new ProtocolException("INVALID_PAYLOAD", message.id(), "Invalid request field", false);
        }
    }
}
