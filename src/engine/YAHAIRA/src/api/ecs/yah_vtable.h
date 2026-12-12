#ifndef YAH_VTABLE_H
#define YAH_VTABLE_H
#include "../core/yah_types.h"
#include "../core/yah_hash.h"
/* readWorld is read-only by contract; writeEntity belongs to nextWorld. */
typedef void (*YAH_ACTION_FN)(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
typedef struct
{
    uint32_t hash;
    YAH_ACTION_FN fn;
} YAH_VTABLE_ENTRY;
typedef struct
{
    YAH_VTABLE_ENTRY *entries;
    int count;
    int capacity;
} YAH_VTABLE;
YAH_VTABLE *yahCreateVTable(int capacity);
int yahVTableRegister(YAH_VTABLE *vt, const char *actionName, YAH_ACTION_FN fn);
void yahVTableDispatch(YAH_VTABLE *vt, uint32_t actionHash, YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
int yahVTableDispatchProperty(YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *target, uint32_t keyHash, float dt);
int yahVTableDispatchEntities(YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *writeWorld, float dt);
void yahVTableDispatchEntity(YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
void yahVTableDispatchWorld(YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *writeWorld, float dt);
YAH_DICT *yahWorldGetEntity(YAH_DICT *world, const char *entityName);
void yahFreeVTable(YAH_VTABLE *vt);
#endif
