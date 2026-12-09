#include "yah_vtable.h"
#include <stdlib.h>
#include <limits.h>
YAH_VTABLE *yahCreateVTable(int capacity)
{
    YAH_VTABLE *vt = calloc(1, sizeof(*vt));
    if (!vt)
    {
        return NULL;
    }
    vt->capacity = capacity > 0 ? capacity : 16;
    vt->entries = calloc((size_t)vt->capacity, sizeof(*vt->entries));
    if (!vt->entries)
    {
        free(vt);
        return NULL;
    }
    return vt;
}
int yahVTableRegister(YAH_VTABLE *vt, const char *actionName, YAH_ACTION_FN fn)
{
    if (!vt || !actionName || !fn)
    {
        return -1;
    }
    uint32_t hash = yahHashString(actionName);
    for (int i = 0; i < vt->count; i++)
    {
        if (vt->entries[i].hash == hash)
        {
            vt->entries[i].fn = fn;
            return 0;
        }
    }
    if (vt->count == vt->capacity)
    {
        if (vt->capacity > INT_MAX / 2 || (size_t)vt->capacity * 2 > SIZE_MAX / sizeof(*vt->entries))
        {
            return -1;
        }
        int capacity = vt->capacity * 2;
        YAH_VTABLE_ENTRY *entries = realloc(vt->entries, (size_t)capacity * sizeof(*entries));
        if (!entries)
        {
            return -1;
        }
        vt->entries = entries;
        vt->capacity = capacity;
    }
    vt->entries[vt->count++] = (YAH_VTABLE_ENTRY){hash, fn};
    return 0;
}
void yahVTableDispatch(YAH_VTABLE *vt, uint32_t actionHash, YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    if (!vt || !readWorld || !writeEntity)
    {
        return;
    }
    for (int i = 0; i < vt->count; i++)
    {
        if (vt->entries[i].hash == actionHash)
        {
            vt->entries[i].fn(readWorld, writeEntity, dt);
            return;
        }
    }
}
int yahVTableDispatchProperty(YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *target, uint32_t keyHash, float dt)
{
    YAH_VALUE *action = yahDictGet(target, keyHash);
    if (!action)
    {
        return 0;
    }
    if (action->type == YAH_TYPE_HASH)
    {
        yahVTableDispatch(vt, action->data.hash, readWorld, target, dt);
        return 0;
    }
    if (action->type != YAH_TYPE_ARRAY)
    {
        return 0;
    }
    int count = action->data.array.count;
    uint32_t local[16];
    uint32_t *hashes = count <= 16 ? local : malloc((size_t)count * sizeof(*hashes));
    if (!hashes)
    {
        return -1;
    }
    int n = 0;
    for (int i = 0; i < count; i++)
    {
        YAH_VALUE *item = &action->data.array.items[i];
        if (item->type == YAH_TYPE_HASH)
        {
            hashes[n++] = item->data.hash;
        }
    }
    for (int i = 0; i < n; i++)
    {
        yahVTableDispatch(vt, hashes[i], readWorld, target, dt);
    }
    if (hashes != local)
    {
        free(hashes);
    }
    return 0;
}
void yahVTableDispatchEntity(YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    yahVTableDispatchProperty(vt, readWorld, writeEntity, yahHashString("action"), dt);
}
int yahVTableDispatchEntities(YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *writeWorld, float dt)
{
    if (!vt || !readWorld || !writeWorld || readWorld == writeWorld)
    {
        return -1;
    }
    static _Thread_local uint32_t actionHash, enabledHash, cameraHash;
    if (!actionHash)
    {
        actionHash = yahHashString("action");
        enabledHash = yahHashString("enabled");
        cameraHash = yahHashString("camera");
    }
    for (int i = 0; i < writeWorld->count; i++)
    {
        YAH_ENTRY *entry = &writeWorld->entries[i];
        if (entry->value.type == YAH_TYPE_DICT && entry->key != cameraHash)
        {
            YAH_DICT *entity = entry->value.data.dict;
            if (yahDictInteger(entity, enabledHash, 1) && yahVTableDispatchProperty(vt, readWorld, entity, actionHash, dt))
            {
                return -1;
            }
        }
    }
    return 0;
}
void yahVTableDispatchWorld(YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *writeWorld, float dt)
{
    yahVTableDispatchEntities(vt, readWorld, writeWorld, dt);
}
YAH_DICT *yahWorldGetEntity(YAH_DICT *world, const char *entityName)
{
    return entityName ? yahDictGetDict(world, yahHashString(entityName)) : NULL;
}
void yahFreeVTable(YAH_VTABLE *vt)
{
    if (vt)
    {
        free(vt->entries);
        free(vt);
    }
}
