#include "yah_physics.h"
#include <math.h>
#include <stdlib.h>
#include <string.h>
#include <limits.h>

typedef struct
{
    uint32_t position[3], velocity[3], extent[3], size, radius, collider, body, trigger, layer, mask;
    uint32_t aabb, circle, aabb3d, dynamic, kinematic, invMass, enabled, camera, events[3], other;
} YAH_PHYSICS_KEYS;
static _Thread_local YAH_PHYSICS_KEYS keys;
static _Thread_local const YAH_CONTACT_EVENT *activeEvent;
static void initKeys(void)
{
    if (!keys.position[0])
    {
        keys.position[0] = yahHashString("x");
        keys.position[1] = yahHashString("y");
        keys.position[2] = yahHashString("z");
        keys.velocity[0] = yahHashString("vx");
        keys.velocity[1] = yahHashString("vy");
        keys.velocity[2] = yahHashString("vz");
        keys.extent[0] = yahHashString("width");
        keys.extent[1] = yahHashString("height");
        keys.extent[2] = yahHashString("depth");
        keys.size = yahHashString("size");
        keys.radius = yahHashString("radius");
        keys.collider = yahHashString("collider");
        keys.body = yahHashString("body");
        keys.trigger = yahHashString("trigger");
        keys.layer = yahHashString("collision_layer");
        keys.mask = yahHashString("collision_mask");
        keys.aabb = yahHashString("aabb");
        keys.circle = yahHashString("circle");
        keys.aabb3d = yahHashString("aabb3d");
        keys.dynamic = yahHashString("dynamic");
        keys.kinematic = yahHashString("kinematic");
        keys.invMass = yahHashString("inv_mass");
        keys.enabled = yahHashString("enabled");
        keys.camera = yahHashString("camera");
        keys.events[0] = yahHashString("on_enter");
        keys.events[1] = yahHashString("on_stay");
        keys.events[2] = yahHashString("on_exit");
        keys.other = yahHashString("contact_other");
    }
}
typedef struct
{
    YAH_DICT *entity;
    uint32_t id, layer, mask;
    float p[3], half[3], invMass;
    int dim, circle, trigger, moving, large, lo[3], hi[3];
} YAH_BODY;
typedef struct
{
    uint32_t a, b;
    YAH_CONTACT contact;
    int trigger;
} YAH_PAIR;
typedef struct
{
    int x, y, z, dim, body, next;
} YAH_CELL;
struct YAH_PHYSICS
{
    float cellSize;
    YAH_BODY *bodies;
    YAH_CELL *cells;
    YAH_PAIR *previous, *pairs;
    int *heads, *stamps, *largeBodies;
    int bodyCapacity, cellCapacity, headCapacity, stampCapacity, largeCapacity, largeCount;
    int previousCount, previousCapacity, pairCount, pairCapacity, cellCount;
};
static void *reserveBlock(void *ptr, int *capacity, int count, size_t width)
{
    if (ptr && count <= *capacity)
    {
        return ptr;
    }
    int n = *capacity ? *capacity : 32;
    while (n < count)
    {
        if (n > INT_MAX / 2)
        {
            return NULL;
        }
        n *= 2;
    }
    if ((size_t)n > SIZE_MAX / width)
    {
        return NULL;
    }
    void *p = realloc(ptr, (size_t)n * width);
    if (p)
    {
        *capacity = n;
    }
    return p;
}
YAH_PHYSICS *yahCreatePhysics(void)
{
    YAH_PHYSICS *physics = calloc(1, sizeof(*physics));
    if (physics)
    {
        physics->cellSize = 2.0f;
    }
    return physics;
}
void yahFreePhysics(YAH_PHYSICS *physics)
{
    if (physics)
    {
        free(physics->bodies);
        free(physics->cells);
        free(physics->heads);
        free(physics->stamps);
        free(physics->largeBodies);
        free(physics->previous);
        free(physics->pairs);
        free(physics);
    }
}
int yahPhysicsSetCellSize(YAH_PHYSICS *physics, float size)
{
    if (!physics || !isfinite(size) || size <= 0)
    {
        return -1;
    }
    physics->cellSize = size;
    return 0;
}
static int readBody(YAH_DICT *entity, uint32_t id, uint32_t shape, YAH_BODY *body)
{
    if (!entity || !yahDictInteger(entity, keys.enabled, 1))
    {
        return 0;
    }
    *body = (YAH_BODY){.entity = entity, .id = id, .dim = 2};
    if (!shape)
    {
        uint32_t *type = yahDictGetHash(entity, keys.collider);
        shape = type ? *type : 0;
    }
    if (shape == keys.aabb3d)
    {
        body->dim = 3;
    }
    else if (shape == keys.circle)
    {
        body->circle = 1;
    }
    else if (shape != keys.aabb)
    {
        return 0;
    }
    float size = yahDictNumber(entity, keys.size, -1);
    float radius = yahDictNumber(entity, keys.radius, -1);
    for (int i = 0; i < body->dim; i++)
    {
        if (!yahDictReadFloat(entity, keys.position[i], &body->p[i]))
        {
            return 0;
        }
        body->half[i] = body->circle ? radius : yahDictNumber(entity, keys.extent[i], size) * 0.5f;
        if (!isfinite(body->p[i]) || !isfinite(body->half[i]) || body->half[i] < 0)
        {
            return 0;
        }
    }
    uint32_t *type = yahDictGetHash(entity, keys.body);
    body->moving = type && (*type == keys.dynamic || *type == keys.kinematic);
    if (type && *type == keys.dynamic)
    {
        body->invMass = yahDictNumber(entity, keys.invMass, 1);
        if (!isfinite(body->invMass) || body->invMass < 0)
        {
            body->invMass = 0;
        }
    }
    body->trigger = yahDictInteger(entity, keys.trigger, 0) != 0;
    body->layer = (uint32_t)yahDictInteger(entity, keys.layer, 1);
    body->mask = (uint32_t)yahDictInteger(entity, keys.mask, -1);
    return 1;
}
static int boxContact(const YAH_BODY *a, const YAH_BODY *b, YAH_CONTACT *out)
{
    float minimum = INFINITY;
    int axis = 0;
    for (int i = 0; i < a->dim; i++)
    {
        float overlap = a->half[i] + b->half[i] - fabsf(b->p[i] - a->p[i]);
        if (overlap < 0 || !isfinite(overlap))
        {
            return 0;
        }
        if (overlap < minimum)
        {
            minimum = overlap;
            axis = i;
        }
    }
    *out = (YAH_CONTACT){.penetration = minimum};
    out->normal[axis] = b->p[axis] < a->p[axis] ? -1 : 1;
    return 1;
}
static int circleContact(const YAH_BODY *a, const YAH_BODY *b, YAH_CONTACT *out)
{
    float x = b->p[0] - a->p[0], y = b->p[1] - a->p[1];
    float distance = hypotf(x, y), radius = a->half[0] + b->half[0];
    if (!isfinite(distance) || !isfinite(radius) || distance > radius)
    {
        return 0;
    }
    *out = (YAH_CONTACT){.normal = {1, 0, 0}, .penetration = radius - distance};
    if (distance > 0)
    {
        out->normal[0] = x / distance;
        out->normal[1] = y / distance;
    }
    return 1;
}
static int boxCircleContact(const YAH_BODY *box, const YAH_BODY *circle, YAH_CONTACT *out)
{
    float dx = circle->p[0] - box->p[0], dy = circle->p[1] - box->p[1];
    float x = dx - fmaxf(-box->half[0], fminf(dx, box->half[0]));
    float y = dy - fmaxf(-box->half[1], fminf(dy, box->half[1]));
    float distance = hypotf(x, y), radius = circle->half[0];
    if (!isfinite(distance) || distance > radius)
    {
        return 0;
    }
    *out = (YAH_CONTACT){0};
    if (distance > 0)
    {
        out->normal[0] = x / distance;
        out->normal[1] = y / distance;
        out->penetration = radius - distance;
    }
    else
    {
        float ox = box->half[0] - fabsf(dx), oy = box->half[1] - fabsf(dy);
        int axis = ox <= oy ? 0 : 1;
        out->normal[axis] = (axis ? dy : dx) < 0 ? -1 : 1;
        out->penetration = radius + (axis ? oy : ox);
    }
    return 1;
}
static int contact(const YAH_BODY *a, const YAH_BODY *b, YAH_CONTACT *out)
{
    if (a->dim != b->dim)
    {
        return 0;
    }
    if (a->circle && b->circle)
    {
        return circleContact(a, b, out);
    }
    if (a->circle)
    {
        if (!boxCircleContact(b, a, out))
        {
            return 0;
        }
        for (int i = 0; i < 3; i++)
        {
            out->normal[i] = -out->normal[i];
        }
        return 1;
    }
    return b->circle ? boxCircleContact(a, b, out) : boxContact(a, b, out);
}
int yahPhysicsContact(YAH_DICT *entityA, YAH_DICT *entityB, YAH_CONTACT *out)
{
    initKeys();
    YAH_BODY a, b;
    return out && readBody(entityA, 0, 0, &a) && readBody(entityB, 0, 0, &b) && contact(&a, &b, out);
}
int yahPhysicsCheckAABB(YAH_DICT *entityA, YAH_DICT *entityB)
{
    initKeys();
    YAH_BODY a, b;
    YAH_CONTACT out;
    return readBody(entityA, 0, keys.aabb, &a) && readBody(entityB, 0, keys.aabb, &b) && boxContact(&a, &b, &out);
}
int yahPhysicsCheckCircle(YAH_DICT *entityA, YAH_DICT *entityB)
{
    initKeys();
    YAH_BODY a, b;
    YAH_CONTACT out;
    return readBody(entityA, 0, keys.circle, &a) && readBody(entityB, 0, keys.circle, &b) && circleContact(&a, &b, &out);
}
static uint32_t cellHash(int x, int y, int z, int dim)
{
    return (uint32_t)x * 73856093u ^ (uint32_t)y * 19349663u ^ (uint32_t)z * 83492791u ^ (uint32_t)dim * 2654435761u;
}
static void cellBounds(YAH_BODY *b, float size)
{
    b->large = 0;
    int count = 1;
    for (int i = 0; i < b->dim; i++)
    {
        double lo = floor(((double)b->p[i] - b->half[i]) / size);
        double hi = floor(((double)b->p[i] + b->half[i]) / size);
        if (lo < INT_MIN || hi >= INT_MAX || hi - lo >= 64 || count * (hi - lo + 1) > 64)
        {
            b->large = 1;
            return;
        }
        b->lo[i] = (int)lo;
        b->hi[i] = (int)hi;
        count *= b->hi[i] - b->lo[i] + 1;
    }
}
static int buildGrid(YAH_PHYSICS *p, int count)
{
    if (count > (INT_MAX - 1) / 4)
    {
        return -1;
    }
    int *heads = reserveBlock(p->heads, &p->headCapacity, count * 4 + 1, sizeof(int));
    if (!heads)
    {
        return -1;
    }
    p->heads = heads;
    int *stamps = reserveBlock(p->stamps, &p->stampCapacity, count, sizeof(int));
    if (!stamps)
    {
        return -1;
    }
    p->stamps = stamps;
    int *largeBodies = reserveBlock(p->largeBodies, &p->largeCapacity, count, sizeof(int));
    if (!largeBodies)
    {
        return -1;
    }
    p->largeBodies = largeBodies;
    for (int i = 0; i < p->headCapacity; i++)
    {
        p->heads[i] = -1;
    }
    if (count)
    {
        memset(p->stamps, 0, (size_t)count * sizeof(int));
    }
    p->cellCount = 0;
    p->largeCount = 0;
    for (int i = 0; i < count; i++)
    {
        YAH_BODY *b = &p->bodies[i];
        cellBounds(b, p->cellSize);
        if (b->large)
        {
            p->largeBodies[p->largeCount++] = i;
            continue;
        }
        for (int x = b->lo[0]; x <= b->hi[0]; x++)
        {
            for (int y = b->lo[1]; y <= b->hi[1]; y++)
            {
                for (int z = b->lo[2]; z <= b->hi[2]; z++)
                {
                    if (p->cellCount == INT_MAX)
                    {
                        return -1;
                    }
                    YAH_CELL *cells = reserveBlock(p->cells, &p->cellCapacity, p->cellCount + 1, sizeof(YAH_CELL));
                    if (!cells)
                    {
                        return -1;
                    }
                    p->cells = cells;
                    uint32_t slot = cellHash(x, y, z, b->dim) & (uint32_t)(p->headCapacity - 1);
                    p->cells[p->cellCount] = (YAH_CELL){x, y, z, b->dim, i, p->heads[slot]};
                    p->heads[slot] = p->cellCount++;
                }
            }
        }
    }
    return 0;
}
static int comparePair(const void *left, const void *right)
{
    const YAH_PAIR *a = left, *b = right;
    if (a->a != b->a)
    {
        return a->a < b->a ? -1 : 1;
    }
    return a->b == b->b ? 0 : a->b < b->b ? -1 : 1;
}
static int recordPair(YAH_PHYSICS *p, int i, int j)
{
    YAH_BODY *a = &p->bodies[i], *b = &p->bodies[j];
    if (!(a->mask & b->layer) || !(b->mask & a->layer) ||
        (!a->trigger && !b->trigger && !a->moving && !b->moving))
    {
        return 0;
    }
    YAH_CONTACT hit;
    if (!contact(a, b, &hit))
    {
        return 0;
    }
    if (p->pairCount == INT_MAX)
    {
        return -1;
    }
    YAH_PAIR *pairs = reserveBlock(p->pairs, &p->pairCapacity, p->pairCount + 1, sizeof(YAH_PAIR));
    if (!pairs)
    {
        return -1;
    }
    p->pairs = pairs;
    if (a->id > b->id)
    {
        YAH_BODY *temp = a;
        a = b;
        b = temp;
        for (int k = 0; k < 3; k++)
        {
            hit.normal[k] = -hit.normal[k];
        }
    }
    p->pairs[p->pairCount++] = (YAH_PAIR){a->id, b->id, hit, a->trigger || b->trigger};
    return 0;
}
static int findPairs(YAH_PHYSICS *p, int count)
{
    p->pairCount = 0;
    if (buildGrid(p, count))
    {
        return -1;
    }
    for (int i = 0; i < count; i++)
    {
        YAH_BODY *b = &p->bodies[i];
        if (b->large)
        {
            for (int j = i + 1; j < count; j++)
            {
                if (recordPair(p, i, j))
                {
                    return -1;
                }
            }
            continue;
        }
        for (int x = b->lo[0]; x <= b->hi[0]; x++)
        {
            for (int y = b->lo[1]; y <= b->hi[1]; y++)
            {
                for (int z = b->lo[2]; z <= b->hi[2]; z++)
                {
                    uint32_t slot = cellHash(x, y, z, b->dim) & (uint32_t)(p->headCapacity - 1);
                    for (int k = p->heads[slot]; k >= 0; k = p->cells[k].next)
                    {
                        YAH_CELL *cell = &p->cells[k];
                        int j = cell->body;
                        if (j > i && cell->x == x && cell->y == y && cell->z == z && cell->dim == b->dim && p->stamps[j] != i + 1)
                        {
                            p->stamps[j] = i + 1;
                            if (recordPair(p, i, j))
                            {
                                return -1;
                            }
                        }
                    }
                }
            }
        }
        for (int k = 0; k < p->largeCount; k++)
        {
            int j = p->largeBodies[k];
            if (j > i && recordPair(p, i, j))
            {
                return -1;
            }
        }
    }
    if (p->pairCount > 1)
    {
        qsort(p->pairs, (size_t)p->pairCount, sizeof(YAH_PAIR), comparePair);
    }
    return 0;
}
static void resolvePair(YAH_DICT *world, const YAH_PAIR *pair)
{
    if (pair->trigger)
    {
        return;
    }
    YAH_BODY a, b;
    YAH_CONTACT hit;
    if (!readBody(yahDictGetDict(world, pair->a), pair->a, 0, &a) ||
        !readBody(yahDictGetDict(world, pair->b), pair->b, 0, &b) || !contact(&a, &b, &hit))
    {
        return;
    }
    float sum = a.invMass + b.invMass;
    if (!isfinite(sum) || sum <= 0)
    {
        return;
    }
    float va[3] = {0}, vb[3] = {0}, relative = 0;
    for (int i = 0; i < a.dim; i++)
    {
        va[i] = a.moving ? yahDictNumber(a.entity, keys.velocity[i], 0) : 0;
        vb[i] = b.moving ? yahDictNumber(b.entity, keys.velocity[i], 0) : 0;
        if (!isfinite(va[i]))
        {
            va[i] = 0;
        }
        if (!isfinite(vb[i]))
        {
            vb[i] = 0;
        }
        relative += (vb[i] - va[i]) * hit.normal[i];
    }
    float impulse = relative < 0 ? -relative / sum : 0;
    for (int i = 0; i < a.dim; i++)
    {
        if (a.invMass && hit.normal[i] != 0)
        {
            yahDictSetFloat(a.entity, keys.position[i], a.p[i] - hit.normal[i] * hit.penetration * (a.invMass / sum));
            if (yahDictHas(a.entity, keys.velocity[i]))
            {
                yahDictSetFloat(a.entity, keys.velocity[i], va[i] - impulse * a.invMass * hit.normal[i]);
            }
        }
        if (b.invMass && hit.normal[i] != 0)
        {
            yahDictSetFloat(b.entity, keys.position[i], b.p[i] + hit.normal[i] * hit.penetration * (b.invMass / sum));
            if (yahDictHas(b.entity, keys.velocity[i]))
            {
                yahDictSetFloat(b.entity, keys.velocity[i], vb[i] + impulse * b.invMass * hit.normal[i]);
            }
        }
    }
}
const YAH_CONTACT_EVENT *yahPhysicsGetEvent(void)
{
    return activeEvent;
}
static int emitEvent(YAH_VTABLE *vt, YAH_DICT *read, YAH_DICT *write, const YAH_PAIR *pair, YAH_CONTACT_PHASE phase, float dt)
{
    for (int side = 0; side < 2; side++)
    {
        YAH_CONTACT_EVENT event = {side ? pair->b : pair->a, side ? pair->a : pair->b, pair->contact, phase, pair->trigger};
        YAH_DICT *entity = yahDictGetDict(write, event.self);
        if (!entity || !yahDictHas(entity, keys.events[phase]))
        {
            continue;
        }
        if (side)
        {
            for (int i = 0; i < 3; i++)
            {
                event.contact.normal[i] = -event.contact.normal[i];
            }
        }
        if (phase == YAH_CONTACT_EXIT)
        {
            event.contact.penetration = 0;
        }
        YAH_VALUE saved = {0};
        YAH_VALUE *old = yahDictGet(entity, keys.other);
        int hadOld = old != NULL;
        if (hadOld && yahCloneValue(old, &saved))
        {
            return -1;
        }
        if (yahDictSetHash(entity, keys.other, event.other))
        {
            yahFreeValue(&saved);
            return -1;
        }
        const YAH_CONTACT_EVENT *previous = activeEvent;
        activeEvent = &event;
        int result = yahVTableDispatchProperty(vt, read, entity, keys.events[phase], dt);
        activeEvent = previous;
        if (hadOld)
        {
            if (yahDictSet(entity, keys.other, saved))
            {
                yahFreeValue(&saved);
                return -1;
            }
        }
        else
        {
            yahDictRemove(entity, keys.other);
        }
        if (result)
        {
            return -1;
        }
    }
    return 0;
}
int yahPhysicsStep(YAH_PHYSICS *p, YAH_VTABLE *vt, YAH_DICT *read, YAH_DICT *write, float dt)
{
    if (!p || !vt || !read || !write || read == write)
    {
        return -1;
    }
    initKeys();
    YAH_BODY *bodies = reserveBlock(p->bodies, &p->bodyCapacity, write->count, sizeof(YAH_BODY));
    if (!bodies)
    {
        return -1;
    }
    p->bodies = bodies;
    int count = 0;
    for (int i = 0; i < write->count; i++)
    {
        YAH_ENTRY *e = &write->entries[i];
        if (e->key != keys.camera && e->value.type == YAH_TYPE_DICT && readBody(e->value.data.dict, e->key, 0, &p->bodies[count]))
        {
            count++;
        }
    }
    if (findPairs(p, count))
    {
        return -1;
    }
    for (int pass = 0; pass < 4; pass++)
    {
        for (int i = 0; i < p->pairCount; i++)
        {
            resolvePair(write, &p->pairs[i]);
        }
    }
    int i = 0, j = 0;
    while (i < p->pairCount || j < p->previousCount)
    {
        int order = i == p->pairCount ? 1 : j == p->previousCount ? -1 : comparePair(&p->pairs[i], &p->previous[j]);
        if (order <= 0)
        {
            if (emitEvent(vt, read, write, &p->pairs[i++], order ? YAH_CONTACT_ENTER : YAH_CONTACT_STAY, dt))
            {
                return -1;
            }
            if (!order)
            {
                j++;
            }
        }
        else if (emitEvent(vt, read, write, &p->previous[j++], YAH_CONTACT_EXIT, dt))
        {
            return -1;
        }
    }
    YAH_PAIR *temp = p->previous;
    p->previous = p->pairs;
    p->pairs = temp;
    int capacity = p->previousCapacity;
    p->previousCapacity = p->pairCapacity;
    p->pairCapacity = capacity;
    p->previousCount = p->pairCount;
    return 0;
}
static int rayBody(const YAH_BODY *b, const float o[3], const double d[3], double limit, double *distance, float normal[3])
{
    memset(normal, 0, 3 * sizeof(float));
    if (b->circle)
    {
        double x = (double)o[0] - b->p[0], y = (double)o[1] - b->p[1];
        double radius = b->half[0];
        if (hypot(x, y) <= radius)
        {
            *distance = 0;
            return 1;
        }
        double dot = x*d[0] + y*d[1];
        double side = d[0]*y - d[1]*x;
        if (dot > 0 || fabs(side) > radius)
        {
            return 0;
        }
        double chord = sqrt(fmax(0, (radius - fabs(side)) * (radius + fabs(side))));
        *distance = -dot - chord;
        if (*distance < 0 || *distance > limit)
        {
            return 0;
        }
        if (radius > 0)
        {
            normal[0] = (float)((-d[0]*chord - d[1]*side) / radius);
            normal[1] = (float)((-d[1]*chord + d[0]*side) / radius);
        }
        return 1;
    }
    double tEnter = 0, tExit = limit;
    for (int i = 0; i < b->dim; i++)
    {
        double lo = (double)b->p[i] - b->half[i], hi = (double)b->p[i] + b->half[i];
        if (d[i] == 0)
        {
            if (o[i] < lo || o[i] > hi)
            {
                return 0;
            }
            continue;
        }
        double t1 = (lo - o[i]) / d[i], t2 = (hi - o[i]) / d[i];
        if (fmin(t1, t2) > tEnter)
        {
            tEnter = fmin(t1, t2);
            memset(normal, 0, 3 * sizeof(float));
            normal[i] = d[i] > 0 ? -1 : 1;
        }
        tExit = fmin(tExit, fmax(t1, t2));
        if (tEnter > tExit)
        {
            return 0;
        }
    }
    *distance = tEnter;
    return 1;
}
int yahPhysicsRaycast(YAH_DICT *world, const float origin[3], const float direction[3], float maxDistance,
    uint32_t mask, int dimensions, int includeTriggers, YAH_RAY_HIT *out)
{
    if (!world || !origin || !direction || !out || (dimensions != 2 && dimensions != 3) || !isfinite(maxDistance) || maxDistance < 0)
    {
        return 0;
    }
    initKeys();
    double length = 0, d[3] = {0};
    for (int i = 0; i < dimensions; i++)
    {
        if (!isfinite(origin[i]) || !isfinite(direction[i]))
        {
            return 0;
        }
        length = hypot(length, direction[i]);
    }
    if (!isfinite(length) || length == 0)
    {
        return 0;
    }
    for (int i = 0; i < dimensions; i++)
    {
        d[i] = direction[i] / length;
    }
    int found = 0;
    double closest = maxDistance;
    for (int i = 0; i < world->count; i++)
    {
        YAH_ENTRY *e = &world->entries[i];
        YAH_BODY b;
        double distance;
        float normal[3];
        if (e->key != keys.camera && e->value.type == YAH_TYPE_DICT && readBody(e->value.data.dict, e->key, 0, &b) &&
            b.dim == dimensions && (mask & b.layer) && (includeTriggers || !b.trigger) &&
            rayBody(&b, origin, d, closest, &distance, normal) && (!found || distance < closest || e->key < out->entity))
        {
            found = 1;
            closest = distance;
            *out = (YAH_RAY_HIT){.entity = e->key, .distance = (float)distance};
            memcpy(out->normal, normal, sizeof(normal));
            for (int j = 0; j < dimensions; j++)
            {
                out->point[j] = (float)(origin[j] + d[j] * distance);
            }
        }
    }
    return found;
}
