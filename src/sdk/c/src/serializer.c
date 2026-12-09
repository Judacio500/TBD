/* PROVIDED
 * 1. Clone    -> Capture the consolidated world on the owner thread.
 * 2. Walk     -> Visit each dictionary entry or array element recursively.
 * 3. Encode   -> Preserve explicit types and unsigned hashes.
 * 4. Wrap     -> Attach room, sequence and tick metadata.
 * 5. Release  -> Free the cloned world; return an owned cJSON tree.
 */
#include "serializer.h"
#include "game_adapter.h"
#include <math.h>
#include <limits.h>

#define SDK_MAX_DEPTH 64u
#define SDK_MAX_SEQ UINT64_C(9007199254740991)

/* Transfers child ownership even on failure. */
static bool addField(cJSON *object, const char *key, cJSON *child)
{
    if(child && cJSON_AddItemToObject(object, key, child))
    {
        return true;
    }
    cJSON_Delete(child);
    return false;
}

static bool append(cJSON *array, cJSON *child)
{
    if(child && cJSON_AddItemToArray(array, child))
    {
        return true;
    }
    cJSON_Delete(child);
    return false;
}

static cJSON *encodeNode(const YAH_VALUE *value, unsigned depth, const uint32_t *key);

static cJSON *encodeDict(const YAH_DICT *dict, unsigned depth)
{
    if(!dict || dict->count < 0 || (dict->count && !dict->entries))
    {
        return NULL;
    }
    cJSON *array = cJSON_CreateArray();
    if(!array)
    {
        return NULL;
    }
    for(int i = 0; i < dict->count; i++)
    {
        const YAH_ENTRY *entry = &dict->entries[i];
        if(!append(array, encodeNode(&entry->value, depth + 1, &entry->key)))
        {
            cJSON_Delete(array);
            return NULL;
        }
    }
    return array;
}

static cJSON *encodeArray(const YAH_VALUE *value, unsigned depth)
{
    if(value->data.array.count < 0 || (value->data.array.count && !value->data.array.items))
    {
        return NULL;
    }
    cJSON *array = cJSON_CreateArray();
    if(!array)
    {
        return NULL;
    }
    for(int i = 0; i < value->data.array.count; i++)
    {
        if(!append(array, encodeNode(&value->data.array.items[i], depth + 1, NULL)))
        {
            cJSON_Delete(array);
            return NULL;
        }
    }
    return array;
}

static cJSON *encodeVec4(const float vec[4])
{
    cJSON *array = cJSON_CreateArray();
    if(!array)
    {
        return NULL;
    }
    for(int i = 0; i < 4; i++)
    {
        if(!isfinite(vec[i]) || !append(array, cJSON_CreateNumber((double)vec[i])))
        {
            cJSON_Delete(array);
            return NULL;
        }
    }
    return array;
}

static cJSON *encodeNode(const YAH_VALUE *value, unsigned depth, const uint32_t *key)
{
    if(!value || depth > SDK_MAX_DEPTH)
    {
        return NULL;
    }
    const char *type = NULL;
    cJSON *data = NULL;
    switch(value->type)
    {
        case YAH_TYPE_NIL:
            type = "nil";
            data = cJSON_CreateNull();
            break;
        case YAH_TYPE_INT:
            type = "int";
            data = cJSON_CreateNumber((double)value->data.i);
            break;
        case YAH_TYPE_FLOAT:
            type = "float";
            if(isfinite(value->data.f))
            {
                data = cJSON_CreateNumber((double)value->data.f);
            }
            break;
        case YAH_TYPE_HASH:
            type = "hash";
            data = cJSON_CreateNumber((double)value->data.hash);
            break;
        case YAH_TYPE_VEC4:
            type = "vec4";
            data = encodeVec4(value->data.vec);
            break;
        case YAH_TYPE_ARRAY:
            type = "array";
            data = encodeArray(value, depth);
            break;
        case YAH_TYPE_DICT:
            type = "dict";
            data = encodeDict(value->data.dict, depth);
            break;
        default:
            return NULL;
    }
    if(!data)
    {
        return NULL;
    }
    cJSON *node = cJSON_CreateObject();
    if(!node || (key && !cJSON_AddNumberToObject(node, "key", (double)*key)) ||
       !cJSON_AddStringToObject(node, "type", type))
    {
        cJSON_Delete(data);
        cJSON_Delete(node);
        return NULL;
    }
    if(!addField(node, "value", data))
    {
        cJSON_Delete(node);
        return NULL;
    }
    return node;
}

cJSON *serializerWorld(const YAH_DICT *world)
{
    /* Borrowed root, never freed by this function. */
    YAH_VALUE root = {.type = YAH_TYPE_DICT, .data.dict = (YAH_DICT *)world};
    return encodeNode(&root, 1, NULL);
}

cJSON *serializerSnapshot(const SDK_RUNTIME *runtime)
{
    if(!runtime || !runtime->loop || runtime->seq > SDK_MAX_SEQ || runtime->tick > SDK_MAX_SEQ)
    {
        return NULL;
    }
    YAH_DICT *world = yahGameLoopSnapshot(runtime->loop);
    if(!world)
    {
        return NULL;
    }
    if(!gameProjectWorld(runtime, world))
    {
        yahFreeDict(world);
        return NULL;
    }
    cJSON *typedWorld = serializerWorld(world);
    yahFreeDict(world);
    if(!typedWorld)
    {
        return NULL;
    }
    cJSON *snapshot = cJSON_CreateObject();
    if(!snapshot || !cJSON_AddStringToObject(snapshot, "room_id", runtime->roomId) ||
       !cJSON_AddNumberToObject(snapshot, "seq", (double)runtime->seq) ||
       !cJSON_AddNumberToObject(snapshot, "tick", (double)runtime->tick))
    {
        cJSON_Delete(typedWorld);
        cJSON_Delete(snapshot);
        return NULL;
    }
    if(!addField(snapshot, "world", typedWorld))
    {
        cJSON_Delete(snapshot);
        return NULL;
    }
    return snapshot;
}
