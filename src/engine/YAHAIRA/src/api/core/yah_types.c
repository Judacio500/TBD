#include "yah_types.h"
#include <limits.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>

static int reserveEntries(YAH_DICT *dict, int count)
{
    if (count <= dict->capacity)
    {
        return 0;
    }
    int capacity = dict->capacity > 0 && dict->capacity <= INT_MAX / 2 ? dict->capacity * 2 : count;
    if (capacity < count)
    {
        capacity = count;
    }
    if ((size_t)capacity > SIZE_MAX / sizeof(YAH_ENTRY))
    {
        return -1;
    }
    YAH_ENTRY *entries = realloc(dict->entries, (size_t)capacity * sizeof(*entries));
    if (!entries)
    {
        return -1;
    }
    dict->entries = entries;
    dict->capacity = capacity;
    return 0;
}

YAH_DICT *yahCreateDict(int initialCapacity)
{
    YAH_DICT *dict = calloc(1, sizeof(*dict));
    if (!dict || reserveEntries(dict, initialCapacity > 0 ? initialCapacity : 10))
    {
        free(dict);
        return NULL;
    }
    return dict;
}

void yahFreeValue(YAH_VALUE *value)
{
    if (!value)
    {
        return;
    }
    if (value->type == YAH_TYPE_DICT)
    {
        yahFreeDict(value->data.dict);
    }
    else if (value->type == YAH_TYPE_ARRAY)
    {
        for (int i = 0; i < value->data.array.count; i++)
        {
            yahFreeValue(&value->data.array.items[i]);
        }
        free(value->data.array.items);
    }
    *value = (YAH_VALUE){0};
}

void yahFreeDict(YAH_DICT *dict)
{
    if (!dict)
    {
        return;
    }
    for (int i = 0; i < dict->count; i++)
    {
        yahFreeValue(&dict->entries[i].value);
    }
    free(dict->buckets);
    free(dict->entries);
    free(dict);
}

YAH_VALUE yahValueFromInt(int i)
{
    return (YAH_VALUE){.type = YAH_TYPE_INT, .data.i = i};
}
YAH_VALUE yahValueFromFloat(float f)
{
    return (YAH_VALUE){.type = YAH_TYPE_FLOAT, .data.f = f};
}
YAH_VALUE yahValueFromDict(YAH_DICT *dict)
{
    return (YAH_VALUE){.type = YAH_TYPE_DICT, .data.dict = dict};
}
YAH_VALUE yahValueFromVec4(const float vec[4])
{
    YAH_VALUE value = {0};
    if (vec)
    {
        value.type = YAH_TYPE_VEC4;
        memcpy(value.data.vec, vec, sizeof(value.data.vec));
    }
    return value;
}
YAH_VALUE yahValueFromHash(uint32_t hashVal)
{
    return (YAH_VALUE){.type = YAH_TYPE_HASH, .data.hash = hashVal};
}
YAH_VALUE yahValueFromArray(YAH_VALUE *itemsArray, int itemCount)
{
    return (YAH_VALUE){.type = YAH_TYPE_ARRAY, .data.array = {itemsArray, itemCount}};
}
static uint32_t bucketStart(const YAH_DICT *dict, uint32_t key)
{
    key ^= key >> 16;
    key *= 0x7feb352du;
    key ^= key >> 15;
    return key & (uint32_t)(dict->bucketCapacity - 1);
}
static int findEntry(const YAH_DICT *dict, uint32_t key)
{
    if (!dict)
    {
        return -1;
    }
    if (dict->buckets)
    {
        uint32_t slot = bucketStart(dict, key);
        while (dict->buckets[slot])
        {
            int i = (int)dict->buckets[slot] - 1;
            if (dict->entries[i].key == key)
            {
                return i;
            }
            slot = (slot + 1) & (uint32_t)(dict->bucketCapacity - 1);
        }
        return -1;
    }
    for (int i = 0; i < dict->count; i++)
    {
        if (dict->entries[i].key == key)
        {
            return i;
        }
    }
    return -1;
}
static uint32_t *entryBucket(YAH_DICT *dict, uint32_t key)
{
    uint32_t slot = bucketStart(dict, key);
    while (dict->buckets[slot] && dict->entries[dict->buckets[slot] - 1].key != key)
    {
        slot = (slot + 1) & (uint32_t)(dict->bucketCapacity - 1);
    }
    return &dict->buckets[slot];
}
static void rebuildBuckets(YAH_DICT *dict)
{
    if (dict->buckets)
    {
        memset(dict->buckets, 0, (size_t)dict->bucketCapacity * sizeof(uint32_t));
        for (int i = 0; i < dict->count; i++)
        {
            *entryBucket(dict, dict->entries[i].key) = (uint32_t)i + 1;
        }
    }
}
static int reserveBuckets(YAH_DICT *dict, int count)
{
    if (count < 16 && !dict->buckets)
    {
        return 0;
    }
    int capacity = dict->bucketCapacity ? dict->bucketCapacity : 32;
    while (count > capacity - capacity / 4)
    {
        if (capacity > INT_MAX / 2)
        {
            return -1;
        }
        capacity *= 2;
    }
    if (capacity == dict->bucketCapacity)
    {
        return 0;
    }
    uint32_t *buckets = calloc((size_t)capacity, sizeof(*buckets));
    if (!buckets)
    {
        return -1;
    }
    free(dict->buckets);
    dict->buckets = buckets;
    dict->bucketCapacity = capacity;
    rebuildBuckets(dict);
    return 0;
}
YAH_VALUE *yahDictGet(YAH_DICT *dict, uint32_t keyHash)
{
    int i = findEntry(dict, keyHash);
    return i < 0 ? NULL : &dict->entries[i].value;
}
int yahDictHas(YAH_DICT *dict, uint32_t keyHash)
{
    return findEntry(dict, keyHash) >= 0;
}
int yahDictRemove(YAH_DICT *dict, uint32_t keyHash)
{
    int i = findEntry(dict, keyHash);
    if (i < 0)
    {
        return 0;
    }
    yahFreeValue(&dict->entries[i].value);
    dict->count--;
    memmove(dict->entries + i, dict->entries + i + 1, (size_t)(dict->count - i) * sizeof(YAH_ENTRY));
    rebuildBuckets(dict);
    return 1;
}
int yahDictReadFloat(YAH_DICT *dict, uint32_t keyHash, float *out)
{
    YAH_VALUE *value = yahDictGet(dict, keyHash);
    if (!out || !value || (value->type != YAH_TYPE_FLOAT && value->type != YAH_TYPE_INT))
    {
        return 0;
    }
    *out = value->type == YAH_TYPE_FLOAT ? value->data.f : (float)value->data.i;
    return 1;
}
int yahDictReadInt(YAH_DICT *dict, uint32_t keyHash, int *out)
{
    YAH_VALUE *value = yahDictGet(dict, keyHash);
    if (!value || !out)
    {
        return 0;
    }
    if (value->type == YAH_TYPE_INT)
    {
        *out = value->data.i;
        return 1;
    }
    double n = value->type == YAH_TYPE_FLOAT ? value->data.f : NAN;
    if (!isfinite(n) || n < INT_MIN || n > INT_MAX || floor(n) != n)
    {
        return 0;
    }
    *out = (int)n;
    return 1;
}
float yahDictNumber(YAH_DICT *dict, uint32_t keyHash, float fallback)
{
    float n;
    return yahDictReadFloat(dict, keyHash, &n) ? n : fallback;
}
int yahDictInteger(YAH_DICT *dict, uint32_t keyHash, int fallback)
{
    int n;
    return yahDictReadInt(dict, keyHash, &n) ? n : fallback;
}
int yahDictSet(YAH_DICT *dict, uint32_t keyHash, YAH_VALUE val)
{
    if (!dict || (val.type == YAH_TYPE_ARRAY && (val.data.array.count < 0 || (val.data.array.count && !val.data.array.items))))
    {
        return -1;
    }
    YAH_VALUE *old = yahDictGet(dict, keyHash);
    if (old)
    {
        if (!(old->type == val.type && ((val.type == YAH_TYPE_DICT && old->data.dict == val.data.dict) ||
            (val.type == YAH_TYPE_ARRAY && old->data.array.items == val.data.array.items))))
        {
            yahFreeValue(old);
        }
        *old = val;
        return 0;
    }
    if (dict->count == INT_MAX || reserveEntries(dict, dict->count + 1) || reserveBuckets(dict, dict->count + 1))
    {
        return -1;
    }
    dict->entries[dict->count++] = (YAH_ENTRY){keyHash, val};
    if (dict->buckets)
    {
        *entryBucket(dict, keyHash) = (uint32_t)dict->count;
    }
    return 0;
}
int yahDictSetFloat(YAH_DICT *dict, uint32_t keyHash, float f)
{
    return yahDictSet(dict, keyHash, yahValueFromFloat(f));
}
int yahDictSetInt(YAH_DICT *dict, uint32_t keyHash, int i)
{
    return yahDictSet(dict, keyHash, yahValueFromInt(i));
}
int yahDictSetDict(YAH_DICT *dict, uint32_t keyHash, YAH_DICT *subDict)
{
    return yahDictSet(dict, keyHash, yahValueFromDict(subDict));
}
int yahDictSetVec4(YAH_DICT *dict, uint32_t keyHash, const float vec[4])
{
    return vec ? yahDictSet(dict, keyHash, yahValueFromVec4(vec)) : -1;
}
int yahDictSetHash(YAH_DICT *dict, uint32_t keyHash, uint32_t hashVal)
{
    return yahDictSet(dict, keyHash, yahValueFromHash(hashVal));
}
int yahDictSetArray(YAH_DICT *dict, uint32_t keyHash, YAH_VALUE *itemsArray, int itemCount)
{
    return yahDictSet(dict, keyHash, yahValueFromArray(itemsArray, itemCount));
}
float *yahDictGetFloat(YAH_DICT *dict, uint32_t keyHash)
{
    YAH_VALUE *val = yahDictGet(dict, keyHash);
    return val && val->type == YAH_TYPE_FLOAT ? &val->data.f : NULL;
}
int *yahDictGetInt(YAH_DICT *dict, uint32_t keyHash)
{
    YAH_VALUE *val = yahDictGet(dict, keyHash);
    return val && val->type == YAH_TYPE_INT ? &val->data.i : NULL;
}
float *yahDictGetVec4(YAH_DICT *dict, uint32_t keyHash)
{
    YAH_VALUE *val = yahDictGet(dict, keyHash);
    return val && val->type == YAH_TYPE_VEC4 ? val->data.vec : NULL;
}
uint32_t *yahDictGetHash(YAH_DICT *dict, uint32_t keyHash)
{
    YAH_VALUE *val = yahDictGet(dict, keyHash);
    return val && val->type == YAH_TYPE_HASH ? &val->data.hash : NULL;
}
YAH_DICT *yahDictGetDict(YAH_DICT *dict, uint32_t keyHash)
{
    YAH_VALUE *val = yahDictGet(dict, keyHash);
    return val && val->type == YAH_TYPE_DICT ? val->data.dict : NULL;
}
YAH_VALUE *yahDictGetArray(YAH_DICT *dict, uint32_t keyHash, int *outCount)
{
    YAH_VALUE *val = yahDictGet(dict, keyHash);
    if (outCount)
    {
        *outCount = val && val->type == YAH_TYPE_ARRAY ? val->data.array.count : 0;
    }
    return val && val->type == YAH_TYPE_ARRAY ? val->data.array.items : NULL;
}

static int syncValue(const YAH_VALUE *src, YAH_VALUE *dst)
{
    if (src->type != dst->type)
    {
        yahFreeValue(dst);
        dst->type = src->type;
    }
    if (src->type == YAH_TYPE_DICT)
    {
        if (!src->data.dict)
        {
            yahFreeDict(dst->data.dict);
            dst->data.dict = NULL;
            return 0;
        }
        if (!dst->data.dict)
        {
            dst->data.dict = yahCreateDict(src->data.dict->capacity);
        }
        return dst->data.dict ? yahSyncDictDeep(src->data.dict, dst->data.dict) : -1;
    }
    if (src->type == YAH_TYPE_ARRAY)
    {
        int oldCount = dst->data.array.count;
        int count = src->data.array.count;
        if (count > oldCount)
        {
            if ((size_t)count > SIZE_MAX / sizeof(YAH_VALUE))
            {
                return -1;
            }
            YAH_VALUE *items = realloc(dst->data.array.items, (size_t)count * sizeof(*items));
            if (!items)
            {
                return -1;
            }
            dst->data.array.items = items;
            memset(items + oldCount, 0, (size_t)(count - oldCount) * sizeof(*items));
        }
        for (int i = count; i < oldCount; i++)
        {
            yahFreeValue(&dst->data.array.items[i]);
        }
        dst->data.array.count = count;
        for (int i = 0; i < count; i++)
        {
            if (syncValue(&src->data.array.items[i], &dst->data.array.items[i]))
            {
                return -1;
            }
        }
        return 0;
    }
    *dst = *src;
    return 0;
}
int yahSyncDictDeep(const YAH_DICT *src, YAH_DICT *dst)
{
    if (!src || !dst)
    {
        return -1;
    }
    if (src == dst)
    {
        return 0;
    }
    if (reserveEntries(dst, src->count))
    {
        return -1;
    }
    for (int i = 0; i < src->count; i++)
    {
        uint32_t key = src->entries[i].key;
        int found = findEntry(dst, key);
        if (found < 0)
        {
            if (yahDictSet(dst, key, (YAH_VALUE){0}))
            {
                return -1;
            }
            found = dst->count - 1;
        }
        if (found != i)
        {
            if (dst->buckets)
            {
                uint32_t *first = entryBucket(dst, dst->entries[i].key);
                uint32_t *second = entryBucket(dst, key);
                *first = (uint32_t)found + 1;
                *second = (uint32_t)i + 1;
            }
            YAH_ENTRY temp = dst->entries[i];
            dst->entries[i] = dst->entries[found];
            dst->entries[found] = temp;
        }
        if (syncValue(&src->entries[i].value, &dst->entries[i].value))
        {
            return -1;
        }
    }
    int changed = dst->count != src->count;
    for (int i = src->count; i < dst->count; i++)
    {
        yahFreeValue(&dst->entries[i].value);
    }
    dst->count = src->count;
    if (changed)
    {
        rebuildBuckets(dst);
    }
    return 0;
}
YAH_DICT *yahCloneDict(const YAH_DICT *src)
{
    if (!src)
    {
        return NULL;
    }
    YAH_DICT *dst = yahCreateDict(src->capacity);
    if (!dst || yahSyncDictDeep(src, dst))
    {
        yahFreeDict(dst);
        return NULL;
    }
    return dst;
}

int yahCloneValue(const YAH_VALUE *src, YAH_VALUE *dst)
{
    if (!src || !dst || src == dst)
    {
        return -1;
    }
    YAH_VALUE copy = {0};
    if (syncValue(src, &copy))
    {
        yahFreeValue(&copy);
        return -1;
    }
    yahFreeValue(dst);
    *dst = copy;
    return 0;
}
