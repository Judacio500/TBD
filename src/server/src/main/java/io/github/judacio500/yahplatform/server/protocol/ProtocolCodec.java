package io.github.judacio500.yahplatform.server.protocol;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/* C03–C05 envelope codec. Stream requests require IDs; UDP and multicast forbid them. Operation-specific validation remains in dispatchers. */
public final class ProtocolCodec
{
    private ProtocolCodec() {}

    public static ProtocolMessage decodeRequest(String text)
    {
        return decode(text, true);
    }

    public static ProtocolMessage decodeDatagram(String text)
    {
        return decode(text, false);
    }

    private static boolean validId(String value)
    {
        return value != null && value.matches("[\\x21-\\x7E]{1,64}");
    }

    private static ProtocolMessage decode(String text, boolean request)
    {
        ObjectNode root;
        try
        {
            root = JsonUtils.parseObject(text);
        }
        catch(IllegalArgumentException e)
        {
            throw new ProtocolException("BAD_JSON", null, "Invalid JSON", true);
        }
        JsonNode idNode = root.get("id");
        String id = idNode != null && idNode.isTextual() ? idNode.textValue() : null;
        if(request ? !validId(id) : idNode != null)
        {
            throw new ProtocolException("INVALID_PAYLOAD", null, "Invalid correlation ID", true);
        }
        JsonNode version = root.get("version");
        if(version == null || !version.isIntegralNumber() || !version.canConvertToInt() || version.intValue() != 1)
        {
            throw new ProtocolException("UNSUPPORTED_VERSION", id, "Expected version 1", true);
        }
        try
        {
            String type = JsonUtils.text(root, "type");
            if(!type.matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*"))
            {
                throw new IllegalArgumentException();
            }
            return new ProtocolMessage(type, id, JsonUtils.requireObject(root.get("payload"), "payload"));
        }
        catch(IllegalArgumentException e)
        {
            throw new ProtocolException("INVALID_PAYLOAD", id, "Invalid envelope", false);
        }
    }

    public static ObjectNode message(String type, String id, ObjectNode payload)
    {
        if(type == null || !type.matches("[a-z][a-z0-9]*(?:_[a-z0-9]+)*") || (id != null && !validId(id)) || payload == null)
        {
            throw new IllegalArgumentException("Invalid outbound envelope");
        }
        ObjectNode root = JsonUtils.object();
        root.put("version", 1);
        root.put("type", type);
        if(id != null)
        {
            root.put("id", id);
        }
        root.set("payload", payload.deepCopy());
        return root;
    }

    public static ObjectNode error(String id, String code, String message, boolean fatal)
    {
        ObjectNode payload = JsonUtils.object();
        payload.put("code", code);
        payload.put("message", message);
        payload.put("fatal", fatal);
        return message("error", id, payload);
    }
}
