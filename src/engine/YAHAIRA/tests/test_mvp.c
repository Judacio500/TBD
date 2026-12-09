#include "yah.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>

static uint32_t hash(const char *key)
{
    return yahHashString(key);
}
static float number(YAH_DICT *dict, const char *key)
{
    return yahDictNumber(dict, hash(key), NAN);
}
static void assertNear(float actual, float expected)
{
    assert(fabsf(actual - expected) < 0.001f);
}
static YAH_DICT *entity(YAH_GAME_LOOP *loop, const char *name)
{
    return yahWorldGetEntity(loop->currentWorld, name);
}
static void step(YAH_GAME_LOOP *loop)
{
    yahGameLoopTick(loop, loop->fixedDeltaTime);
    assert(!loop->lastError);
}
static void testIndex(void)
{
    YAH_DICT *a = yahCreateDict(1), *b = yahCreateDict(1);
    assert(a && b);
    for (uint32_t i = 0; i < 5000; i++)
    {
        assert(!yahDictSetInt(a, i, (int)i));
        assert(!yahDictSetInt(b, 4999 - i, (int)i));
    }
    assert(a->bucketCapacity && b->bucketCapacity);
    for (uint32_t i = 0; i < 5000; i++)
    {
        assert(yahDictInteger(a, i, -1) == (int)i);
    }
    for (uint32_t i = 0; i < 100; i++)
    {
        assert(yahDictRemove(a, i * 17));
        assert(!yahDictHas(a, i * 17));
    }
    assert(!yahSyncDictDeep(a, b));
    assert(a->count == b->count);
    for (int i = 0; i < a->count; i++)
    {
        assert(a->entries[i].key == b->entries[i].key);
        assert(yahDictInteger(b, a->entries[i].key, -1) == a->entries[i].value.data.i);
    }
    YAH_DICT *c = yahCloneDict(a);
    assert(c && c->count == a->count && c->buckets != a->buckets);
    yahFreeDict(a);
    yahFreeDict(b);
    yahFreeDict(c);
}
static int worldCalls, enterCalls, stayCalls, exitCalls;
static void worldAction(YAH_DICT *readWorld, YAH_DICT *writeWorld, float dt)
{
    (void)readWorld;
    (void)dt;
    worldCalls++;
    yahDictSetInt(writeWorld, hash("world_calls"), worldCalls);
}
static void contactAction(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    (void)dt;
    const YAH_CONTACT_EVENT *event = yahPhysicsGetEvent();
    assert(event && event->other == hash("player") && event->self == hash("sensor"));
    assert(*yahDictGetHash(writeEntity, hash("contact_other")) == event->other);
    if (event->phase == YAH_CONTACT_ENTER)
    {
        enterCalls++;
    }
    else if (event->phase == YAH_CONTACT_STAY)
    {
        stayCalls++;
    }
    else
    {
        exitCalls++;
    }
}
static void collect(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    (void)writeEntity;
    (void)dt;
    const YAH_CONTACT_EVENT *event = yahPhysicsGetEvent();
    if (event && event->other == hash("player"))
    {
        assert(!yahGameLoopQueueDestroy(yahGameLoopActive(), event->self));
    }
}
static void changeActions(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    (void)dt;
    assert(!yahDictSetHash(writeEntity, hash("action"), hash("rotate")));
}
static void testPhysics(void)
{
    const char *scene = "{\"world_action\":\"world\",\"paused\":false,"
        "\"player\":{\"x\":0,\"y\":0,\"vx\":2,\"vy\":0,\"angle\":0,\"rot_speed\":90,\"size\":1,\"body\":\"dynamic\",\"collider\":\"aabb\",\"action\":[\"move_2d\",\"rotate\"]},"
        "\"wall\":{\"x\":2,\"y\":0,\"width\":1,\"height\":10,\"collider\":\"aabb\"},"
        "\"sensor\":{\"x\":0.5,\"y\":0,\"radius\":0.5,\"collider\":\"circle\",\"trigger\":true,\"collision_mask\":1,\"on_enter\":\"contact\",\"on_stay\":\"contact\",\"on_exit\":\"contact\"},"
        "\"coin\":{\"x\":0.5,\"y\":0,\"radius\":0.3,\"collider\":\"circle\",\"trigger\":true,\"on_enter\":\"collect\",\"collision_layer\":2,\"collision_mask\":1},"
        "\"switch\":{\"angle\":0,\"rot_speed\":90,\"action\":[\"change\",\"rotate\"]}}";
    YAH_DICT *world = yahParseJsonString(scene);
    YAH_VTABLE *vt = yahCreateVTable(8);
    assert(world && vt && !yahRegisterActions(vt));
    assert(!yahVTableRegister(vt, "world", worldAction));
    assert(!yahVTableRegister(vt, "contact", contactAction));
    assert(!yahVTableRegister(vt, "collect", collect));
    assert(!yahVTableRegister(vt, "change", changeActions));
    YAH_GAME_LOOP *loop = yahCreateGameLoop(world, vt, 4);
    assert(loop);
    step(loop);
    assertNear(number(entity(loop, "player"), "x"), 0.5f);
    assertNear(number(entity(loop, "switch"), "angle"), 22.5f);
    assert(enterCalls == 1 && !stayCalls && !exitCalls);
    assert(!yahDictHas(entity(loop, "sensor"), hash("contact_other")));
    assert(entity(loop, "coin"));
    step(loop);
    assert(!entity(loop, "coin") && stayCalls == 1);
    step(loop);
    assertNear(number(entity(loop, "player"), "x"), 1);
    assertNear(number(entity(loop, "player"), "vx"), 0);
    assertNear(number(entity(loop, "player"), "angle"), 67.5f);
    assert(!yahGameLoopSetPaused(loop, 1));
    step(loop);
    assert(yahGameLoopIsPaused(loop) && worldCalls == 4);
    assertNear(number(entity(loop, "player"), "angle"), 67.5f);
    assert(!yahGameLoopSetPaused(loop, 0));
    assert(!yahGameLoopQueueFloat(loop, hash("player"), hash("x"), -3));
    step(loop);
    assert(exitCalls == 1 && !yahPhysicsGetEvent() && !yahGameLoopActive());
    YAH_DICT *snapshot = yahGameLoopSnapshot(loop);
    assert(snapshot && snapshot != loop->currentWorld);
    assert(!yahGameLoopQueueSpawn(loop, hash("new"), entity(loop, "player")));
    assert(!yahGameLoopQueueDestroy(loop, hash("player")));
    step(loop);
    assert(!entity(loop, "player") && entity(loop, "new") && yahWorldGetEntity(snapshot, "player"));
    yahFreeDict(snapshot);
    yahFreeGameLoop(loop);
    yahFreeVTable(vt);
}
static void test3D(void)
{
    YAH_DICT *world = yahParseJsonString("{\"a\":{\"x\":0,\"y\":0,\"z\":0,\"size\":2,\"collider\":\"aabb3d\",\"body\":\"dynamic\",\"vz\":2,\"action\":\"move_3d\"},\"b\":{\"x\":0,\"y\":0,\"z\":2,\"size\":2,\"collider\":\"aabb3d\"},\"far\":{\"x\":0,\"y\":0,\"z\":8,\"size\":2,\"collider\":\"aabb3d\"}} ");
    YAH_VTABLE *vt = yahCreateVTable(8);
    assert(world && vt && !yahRegisterActions(vt));
    YAH_GAME_LOOP *loop = yahCreateGameLoop(world, vt, 2);
    assert(loop);
    step(loop);
    assertNear(number(entity(loop, "a"), "z"), 0);
    assertNear(number(entity(loop, "a"), "vz"), 0);
    YAH_RAY_HIT hit;
    float origin[3] = {0,0,-5}, direction[3] = {0,0,2};
    assert(yahPhysicsRaycast(loop->currentWorld, origin, direction, 20, UINT32_MAX, 3, 0, &hit));
    assert(hit.entity == hash("a"));
    assertNear(hit.distance, 4);
    assertNear(hit.normal[2], -1);
    yahFreeGameLoop(loop);
    yahFreeVTable(vt);
}
static void testRayPrecision(void)
{
    YAH_DICT *world = yahParseJsonString("{\"target\":{\"x\":10000,\"y\":0,\"radius\":1,\"collider\":\"circle\"}}");
    assert(world);
    float origin[3] = {0,0,0}, direction[3] = {1,0,0};
    YAH_RAY_HIT hit;
    assert(yahPhysicsRaycast(world, origin, direction, 20000, UINT32_MAX, 2, 0, &hit));
    assertNear(hit.distance, 9999);
    assertNear(hit.normal[0], -1);
    origin[1] = 1.5f;
    assert(!yahPhysicsRaycast(world, origin, direction, 20000, UINT32_MAX, 2, 0, &hit));
    origin[1] = 0;
    assert(!yahPhysicsRaycast(world, origin, direction, 9998, UINT32_MAX, 2, 0, &hit));
    yahFreeDict(world);
}
#define GRID_TEST_COUNT 140
static unsigned char seen[GRID_TEST_COUNT][GRID_TEST_COUNT];
static void gridEvent(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    (void)writeEntity;
    (void)dt;
    const YAH_CONTACT_EVENT *e = yahPhysicsGetEvent();
    assert(e && e->phase == YAH_CONTACT_ENTER && e->self < GRID_TEST_COUNT && e->other < GRID_TEST_COUNT);
    assert(!seen[e->self][e->other]);
    seen[e->self][e->other] = 1;
}
static void testGrid(void)
{
    YAH_DICT *world = yahCreateDict(GRID_TEST_COUNT);
    YAH_VTABLE *vt = yahCreateVTable(1);
    assert(world && vt && !yahVTableRegister(vt, "grid_event", gridEvent));
    uint32_t random = 17;
    for (uint32_t i = 0; i < GRID_TEST_COUNT; i++)
    {
        YAH_DICT *body = yahCreateDict(10);
        assert(body);
        random = random * 1664525u + 1013904223u;
        assert(!yahDictSetFloat(body, hash("x"), (float)(random % 80) / 5 - 8));
        random = random * 1664525u + 1013904223u;
        assert(!yahDictSetFloat(body, hash("y"), (float)(random % 80) / 5 - 8));
        assert(!yahDictSetFloat(body, hash("z"), (float)(i % 7) - 3));
        assert(!yahDictSetFloat(body, hash("size"), i % 29 ? 1.4f : 25));
        assert(!yahDictSetFloat(body, hash("radius"), i % 29 ? 0.7f : 12.5f));
        assert(!yahDictSetHash(body, hash("collider"), hash(i % 3 == 0 ? "aabb3d" : i % 3 == 1 ? "circle" : "aabb")));
        assert(!yahDictSetInt(body, hash("trigger"), 1));
        assert(!yahDictSetHash(body, hash("on_enter"), hash("grid_event")));
        assert(!yahDictSetDict(world, i, body));
    }
    YAH_GAME_LOOP *loop = yahCreateGameLoop(world, vt, 60);
    assert(loop && !yahPhysicsSetCellSize(loop->physics, 0.75f));
    step(loop);
    for (uint32_t i = 0; i < GRID_TEST_COUNT; i++)
    {
        for (uint32_t j = i + 1; j < GRID_TEST_COUNT; j++)
        {
            YAH_CONTACT contact;
            int expected = yahPhysicsContact(yahDictGetDict(loop->currentWorld, i), yahDictGetDict(loop->currentWorld, j), &contact);
            assert(seen[i][j] == expected && seen[j][i] == expected);
        }
    }
    yahFreeGameLoop(loop);
    yahFreeVTable(vt);
}
static void testDynamic(void)
{
    YAH_DICT *world = yahParseJsonString("{\"a\":{\"x\":-0.25,\"y\":0,\"vx\":1,\"radius\":0.5,\"body\":\"dynamic\",\"collider\":\"circle\"},\"b\":{\"x\":0.25,\"y\":0,\"vx\":-1,\"radius\":0.5,\"body\":\"dynamic\",\"collider\":\"circle\"}}");
    YAH_VTABLE *vt = yahCreateVTable(1);
    YAH_GAME_LOOP *loop = yahCreateGameLoop(world, vt, 60);
    assert(loop);
    step(loop);
    assertNear(number(entity(loop, "a"), "x"), -0.5f);
    assertNear(number(entity(loop, "b"), "x"), 0.5f);
    assertNear(number(entity(loop, "a"), "vx"), 0);
    assertNear(number(entity(loop, "b"), "vx"), 0);
    yahFreeGameLoop(loop);
    yahFreeVTable(vt);
}
static void testNumbers(void)
{
    YAH_DICT *d = yahParseJsonString("{\"i\":1,\"f\":1.0,\"b\":true,\"blocks\":[1,2,3,4],\"color\":[1,0,0,1]}");
    assert(d && yahDictGetInt(d, hash("i")) && !yahDictGetFloat(d, hash("i")));
    assert(yahDictGetFloat(d, hash("f")) && yahDictInteger(d, hash("f"), -1) == 1);
    int count;
    assert(yahDictGetArray(d, hash("blocks"), &count) && count == 4);
    assert(yahDictGetVec4(d, hash("color")) && yahDictInteger(d, hash("b"), 0));
    assert(!yahParseJsonString("{\"x\":2147483648}"));
    yahFreeDict(d);
}
int main(void)
{
    testIndex();
    testNumbers();
    testPhysics();
    test3D();
    testRayPrecision();
    testGrid();
    testDynamic();
    YAH_GAME *game = yahOpenGame("apps/test_1/test.json", 60);
    assert(game && yahGameEntity(game, "player"));
    assert(!yahGameSetFloat(game, "player", "vx", 3));
    assert(!yahGameTick(game, 1.0f / 60));
    yahCloseGame(game);
    puts("mvp: OK (index, numeric types, actions, pause, contacts, spawn/destroy, 3D, API)");
    return 0;
}
