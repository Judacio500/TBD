package io.github.judacio500.yahplatform.server.persistence;


import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.*;
import io.github.judacio500.yahplatform.server.protocol.JsonUtils;
import org.bson.Document;
import java.util.*;

/* Explicit mapping avoids interpreting game keys as MongoDB extended-JSON operators. */
final class BsonJson
{
    private BsonJson() {}

    static Document document(ObjectNode node)
    {
        Document result = new Document();
        node.fields().forEachRemaining(e -> result.put(e.getKey(), value(e.getValue())));
        return result;
    }

    private static Object value(JsonNode node)
    {
        if(node.isObject()) return document((ObjectNode)node);
        if(node.isArray())
        {
            List<Object> result = new ArrayList<>();
            node.forEach(child -> result.add(value(child)));
            return result;
        }
        if(node.isNull()) return null;
        if(node.isTextual()) return node.textValue();
        if(node.isBoolean()) return node.booleanValue();
        if(node.isIntegralNumber() && node.canConvertToLong())
        {
            if(node.canConvertToInt()) return node.intValue();
            return node.longValue();
        }
        if(node.isFloatingPointNumber() && Double.isFinite(node.doubleValue())) return node.doubleValue();
        throw new IllegalArgumentException("Unsupported BSON value");
    }

    static ObjectNode object(Document document)
    {
        ObjectNode result = JsonUtils.object();
        document.forEach((key,val) -> result.set(key, json(val)));
        JsonUtils.validateTree(result,0);
        return result;
    }

    private static JsonNode json(Object value)
    {
        JsonNodeFactory f = JsonNodeFactory.instance;
        if(value == null) return f.nullNode();
        if(value instanceof Document d) return object(d);
        if(value instanceof List<?> list)
        {
            ArrayNode a = f.arrayNode();
            list.forEach(v -> a.add(json(v)));
            return a;
        }
        if(value instanceof String s) return f.textNode(s);
        if(value instanceof Boolean b) return f.booleanNode(b);
        if(value instanceof Integer i) return f.numberNode(i.intValue());
        if(value instanceof Long l) return f.numberNode(l.longValue());
        if(value instanceof Double d && Double.isFinite(d)) return f.numberNode(d.doubleValue());
        throw new IllegalArgumentException("Unsupported document value in game data");
    }
}
