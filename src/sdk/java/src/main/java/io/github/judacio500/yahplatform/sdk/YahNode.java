package io.github.judacio500.yahplatform.sdk;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.HashSet;
import java.util.NoSuchElementException;

/** Read-only typed world view. No engine pointers or mutable Jackson nodes escape. */
public final class YahNode
{
    private final JsonNode node;

    YahNode(JsonNode node)
    {
        this.node = node;
    }

    public static long hash(String identifier)
    {
        if(identifier == null || !identifier.matches("[A-Za-z0-9_]+"))
        {
            throw new IllegalArgumentException("Expected an ASCII engine identifier");
        }
        long h = 2166136261L;
        for(int i = 0; i < identifier.length(); i++)
        {
            h = ((h ^ identifier.charAt(i)) * 16777619L) & 0xffffffffL;
        }
        return h;
    }

    public String type()
    {
        return node.get("type").textValue();
    }

    public boolean contains(String name)
    {
        return find(hash(name)) != null;
    }

    public YahNode get(String name)
    {
        return get(hash(name));
    }

    public YahNode get(long key)
    {
        JsonNode found = find(key);
        if(found == null)
        {
            throw new NoSuchElementException("Unknown hash " + key);
        }
        return new YahNode(found);
    }

    private JsonNode find(long key)
    {
        require("dict");
        for(JsonNode child : node.get("value"))
        {
            if(child.get("key").longValue() == key)
            {
                return child;
            }
        }
        return null;
    }

    public YahNode at(int index)
    {
        require("array");
        JsonNode child = node.get("value").get(index);
        if(child == null)
        {
            throw new IndexOutOfBoundsException(index);
        }
        return new YahNode(child);
    }

    public int asInt()
    {
        require("int");
        return node.get("value").intValue();
    }

    public float asFloat()
    {
        require("float");
        return node.get("value").floatValue();
    }

    public long asHash()
    {
        require("hash");
        return node.get("value").longValue();
    }

    public float[] asVec4()
    {
        require("vec4");
        float[] result = new float[4];
        for(int i = 0; i < 4; i++)
        {
            result[i] = node.get("value").get(i).floatValue();
        }
        return result;
    }

    private void require(String expected)
    {
        if(!type().equals(expected))
        {
            throw new IllegalStateException("Expected " + expected + ", got " + type());
        }
    }

    static void validate(JsonNode node, int depth, boolean keyed)
    {
        JsonSupport.requireObject(node, "typed node");
        if(depth > 64 || (!keyed && node.has("key")))
        {
            throw new IllegalArgumentException("Invalid typed node nesting/key");
        }
        if(keyed)
        {
            JsonSupport.integer(node, "key", 0, JsonSupport.MAX_U32);
        }
        String type = JsonSupport.text(node, "type");
        JsonNode v = node.get("value");
        if(v == null)
        {
            throw new IllegalArgumentException("Missing value");
        }
        switch(type)
        {
            case "nil" -> { if(!v.isNull()) throw invalid(); }
            case "int" -> JsonSupport.integer(node, "value", Integer.MIN_VALUE, Integer.MAX_VALUE);
            case "hash" -> JsonSupport.integer(node, "value", 0, JsonSupport.MAX_U32);
            case "float" -> checkFloat(v);
            case "vec4" ->
            {
                if(!v.isArray() || v.size() != 4) throw invalid();
                for(JsonNode part : v) checkFloat(part);
            }
            case "dict", "array" ->
            {
                if(!v.isArray()) throw invalid();
                boolean dict = type.equals("dict");
                HashSet<Long> keys = dict ? new HashSet<>() : null;
                for(JsonNode child : v)
                {
                    validate(child, depth + 1, dict);
                    if(dict && !keys.add(child.get("key").longValue())) throw invalid();
                }
            }
            default -> throw invalid();
        }
    }

    private static void checkFloat(JsonNode value)
    {
        if(!value.isNumber() || !Float.isFinite(value.floatValue())) throw invalid();
    }

    private static IllegalArgumentException invalid()
    {
        return new IllegalArgumentException("Invalid typed world node");
    }
}
