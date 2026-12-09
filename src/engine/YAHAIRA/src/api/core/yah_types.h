#ifndef YAH_TYPES_H
#define YAH_TYPES_H
#include <stdint.h>
typedef enum
{
    YAH_TYPE_NIL = 0, YAH_TYPE_INT, YAH_TYPE_FLOAT, YAH_TYPE_VEC4,
    YAH_TYPE_HASH, YAH_TYPE_ARRAY, YAH_TYPE_DICT
} YAH_TYPE;
struct YAH_DICT;
typedef struct YAH_VALUE
{
    YAH_TYPE type;
    union
    {
        int i;
        float f;
        float vec[4];
        uint32_t hash;
        struct
        {
            struct YAH_VALUE *items;
            int count;
        } array;
        struct YAH_DICT *dict;
    } data;
} YAH_VALUE;
typedef struct
{
    uint32_t key;
    YAH_VALUE value;
} YAH_ENTRY;
typedef struct YAH_DICT
{
    YAH_ENTRY *entries;
    int count;
    int capacity;
    uint32_t *buckets;
    int bucketCapacity;
} YAH_DICT;
YAH_DICT *yahCreateDict(int initialCapacity);
YAH_VALUE yahValueFromInt(int i);
YAH_VALUE yahValueFromFloat(float f);
YAH_VALUE yahValueFromDict(YAH_DICT *dict);
YAH_VALUE yahValueFromVec4(const float vec[4]);
YAH_VALUE yahValueFromHash(uint32_t hashVal);
YAH_VALUE yahValueFromArray(YAH_VALUE *itemsArray, int itemCount);
/* Successful set transfers exclusive ownership of dict/array values. */
int yahDictSet(YAH_DICT *dict, uint32_t keyHash, YAH_VALUE val);
int yahDictSetFloat(YAH_DICT *dict, uint32_t keyHash, float f);
int yahDictSetInt(YAH_DICT *dict, uint32_t keyHash, int i);
int yahDictSetDict(YAH_DICT *dict, uint32_t keyHash, YAH_DICT *subDict);
int yahDictSetVec4(YAH_DICT *dict, uint32_t keyHash, const float vec[4]);
int yahDictSetHash(YAH_DICT *dict, uint32_t keyHash, uint32_t hashVal);
int yahDictSetArray(YAH_DICT *dict, uint32_t keyHash, YAH_VALUE *itemsArray, int itemCount);
YAH_VALUE *yahDictGet(YAH_DICT *dict, uint32_t keyHash);
float *yahDictGetFloat(YAH_DICT *dict, uint32_t keyHash);
int *yahDictGetInt(YAH_DICT *dict, uint32_t keyHash);
float *yahDictGetVec4(YAH_DICT *dict, uint32_t keyHash);
uint32_t *yahDictGetHash(YAH_DICT *dict, uint32_t keyHash);
YAH_DICT *yahDictGetDict(YAH_DICT *dict, uint32_t keyHash);
YAH_VALUE *yahDictGetArray(YAH_DICT *dict, uint32_t keyHash, int *outCount);
int yahDictRemove(YAH_DICT *dict, uint32_t keyHash);
int yahDictReadFloat(YAH_DICT *dict, uint32_t keyHash, float *out);
int yahDictReadInt(YAH_DICT *dict, uint32_t keyHash, int *out);
float yahDictNumber(YAH_DICT *dict, uint32_t keyHash, float fallback);
int yahDictInteger(YAH_DICT *dict, uint32_t keyHash, int fallback);
int yahDictHas(YAH_DICT *dict, uint32_t keyHash);
int yahCloneValue(const YAH_VALUE *src, YAH_VALUE *dst);
YAH_DICT *yahCloneDict(const YAH_DICT *src);
/* 0 success, -1 allocation failure; dst remains valid but may be partially synced. */
int yahSyncDictDeep(const YAH_DICT *src, YAH_DICT *dst);
void yahFreeValue(YAH_VALUE *value);
void yahFreeDict(YAH_DICT *dict);
#endif
