#ifndef YAH_PHYSICS_H
#define YAH_PHYSICS_H
#include "../ecs/yah_vtable.h"
typedef struct
{
    float normal[3];
    float penetration;
} YAH_CONTACT;
typedef enum
{
    YAH_CONTACT_ENTER, YAH_CONTACT_STAY, YAH_CONTACT_EXIT
} YAH_CONTACT_PHASE;
typedef struct
{
    uint32_t self, other;
    YAH_CONTACT contact;
    YAH_CONTACT_PHASE phase;
    int trigger;
} YAH_CONTACT_EVENT;
typedef struct
{
    uint32_t entity;
    float distance;
    float point[3];
    float normal[3];
} YAH_RAY_HIT;
typedef struct YAH_PHYSICS YAH_PHYSICS;
YAH_PHYSICS *yahCreatePhysics(void);
void yahFreePhysics(YAH_PHYSICS *physics);
int yahPhysicsSetCellSize(YAH_PHYSICS *physics, float size);
int yahPhysicsStep(YAH_PHYSICS *physics, YAH_VTABLE *vt, YAH_DICT *readWorld, YAH_DICT *writeWorld, float dt);
const YAH_CONTACT_EVENT *yahPhysicsGetEvent(void);
int yahPhysicsCheckAABB(YAH_DICT *entityA, YAH_DICT *entityB);
int yahPhysicsCheckCircle(YAH_DICT *entityA, YAH_DICT *entityB);
int yahPhysicsContact(YAH_DICT *entityA, YAH_DICT *entityB, YAH_CONTACT *out);
int yahPhysicsRaycast(YAH_DICT *world, const float origin[3], const float direction[3], float maxDistance,
    uint32_t mask, int dimensions, int includeTriggers, YAH_RAY_HIT *out);
#endif
