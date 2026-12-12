package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.core.JsonFactory;
import com.fasterxml.jackson.core.StreamReadConstraints;
import com.fasterxml.jackson.core.StreamReadFeature;
import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** Shared JSON utilities. ObjectNodes returned to callers are independent. */
public final class JsonSupport
{
    static final long MAX_SEQ = 9_007_199_254_740_991L;
    static final long MAX_U32 = 4_294_967_295L;
    private static final ObjectMapper mapper = new ObjectMapper(JsonFactory.builder()
        .enable(StreamReadFeature.STRICT_DUPLICATE_DETECTION)
        .streamReadConstraints(StreamReadConstraints.builder().maxNestingDepth(150).build())
        .build()).enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);

    private JsonSupport() {}

    public static ObjectNode object()
    {
        return mapper.createObjectNode();
    }

    public static ObjectNode parseObject(String text)
    {
        if(text == null || text.startsWith("\uFEFF") || text.indexOf(0) >= 0 ||
           text.getBytes(StandardCharsets.UTF_8).length > Ndjson.MAX_BYTES)
        {
            throw new IllegalArgumentException("Invalid JSON text");
        }
        try
        {
            JsonNode node = mapper.readTree(text);
            ObjectNode result = requireObject(node, "root");
            validateTree(result, 0);
            return result;
        }
        catch(IOException e)
        {
            throw new IllegalArgumentException("Invalid JSON", e);
        }
    }

    static ObjectNode requireObject(JsonNode node, String field)
    {
        if(!(node instanceof ObjectNode object))
        {
            throw new IllegalArgumentException(field + " must be an object");
        }
        return object;
    }

    static void validateTree(JsonNode node, int depth)
    {
        if(node == null || depth > 150 || node.isMissingNode() || node.isPojo() || node.isBinary())
        {
            throw new IllegalArgumentException("Unsupported JSON node");
        }
        if(node.isFloatingPointNumber() && !Double.isFinite(node.doubleValue()))
        {
            throw new IllegalArgumentException("Non-finite number");
        }
        if(node.isTextual() && node.textValue().indexOf(0) >= 0)
        {
            throw new IllegalArgumentException("NUL in JSON string");
        }
        if(node.isObject())
        {
            node.fields().forEachRemaining(field ->
            {
                if(field.getKey().indexOf(0) >= 0)
                {
                    throw new IllegalArgumentException("NUL in key");
                }
                validateTree(field.getValue(), depth + 1);
            });
        }
        else if(node.isArray())
        {
            for(JsonNode child : node)
            {
                validateTree(child, depth + 1);
            }
        }
    }

    static byte[] encode(ObjectNode node)
    {
        validateTree(node, 0);
        try
        {
            byte[] bytes = mapper.writeValueAsBytes(node);
            if(bytes.length > Ndjson.MAX_BYTES)
            {
                throw new IllegalArgumentException("JSON exceeds 1 MiB");
            }
            return bytes;
        }
        catch(IOException e)
        {
            throw new IllegalArgumentException("Cannot encode JSON", e);
        }
    }

    static String text(JsonNode node, String field)
    {
        JsonNode value = node.get(field);
        if(value == null || !value.isTextual() || value.textValue().isEmpty())
        {
            throw new IllegalArgumentException("Missing or invalid " + field);
        }
        return value.textValue();
    }

    static long integer(JsonNode node, String field, long min, long max)
    {
        JsonNode value = node.get(field);
        if(value == null || !value.isIntegralNumber() || !value.canConvertToLong() ||
           value.longValue() < min || value.longValue() > max)
        {
            throw new IllegalArgumentException("Invalid integer: " + field);
        }
        return value.longValue();
    }

    static UUID uuid(JsonNode node, String field)
    {
        String value = text(node, field);
        UUID id = UUID.fromString(value);
        if(!id.toString().equals(value))
        {
            throw new IllegalArgumentException("Noncanonical UUID: " + field);
        }
        return id;
    }

    static boolean bool(JsonNode node, String field)
    {
        JsonNode value = node.get(field);
        if(value == null || !value.isBoolean())
        {
            throw new IllegalArgumentException("Invalid boolean: " + field);
        }
        return value.booleanValue();
    }
}
