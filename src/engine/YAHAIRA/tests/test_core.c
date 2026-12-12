#include "yah.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
static uint32_t xHash, playerHash;
static void inspect(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)dt;
    YAH_DICT *old = yahDictGetDict(readWorld, playerHash);
    assert(old && old != writeEntity);
    float *x = yahDictGetFloat(old, xHash);
    float *target = yahDictGetFloat(writeEntity, xHash);
    assert(x && target && *x == 0 && *target == 9);
    *target += 1;
}
static void testMemory(void)
{
    YAH_DICT *a = yahParseJsonString("{\"a\":{\"x\":1.0,\"arr\":[{\"x\":2.0},[{\"x\":3.0}]]},\"b\":4}");
    assert(a && a->count == 2);
    YAH_DICT *b = yahCloneDict(a);
    assert(b && b != a);
    YAH_DICT *aChild = yahWorldGetEntity(a, "a"), *bChild = yahWorldGetEntity(b, "a");
    assert(aChild && bChild && aChild != bChild);
    int count;
    YAH_VALUE *aArray = yahDictGetArray(aChild, yahHashString("arr"), &count);
    assert(aArray && count == 2);
    YAH_VALUE *bArray = yahDictGetArray(bChild, yahHashString("arr"), &count);
    assert(bArray && bArray != aArray && aArray[0].data.dict != bArray[0].data.dict);
    assert(aArray[1].data.array.items != bArray[1].data.array.items);
    *yahDictGetFloat(aArray[0].data.dict, xHash) = 7;
    assert(*yahDictGetFloat(bArray[0].data.dict, xHash) == 2);
    assert(yahSyncDictDeep(a, b) == 0);
    assert(yahWorldGetEntity(b, "a") == bChild && yahDictGetArray(bChild, yahHashString("arr"), &count) == bArray);
    assert(*yahDictGetFloat(bArray[0].data.dict, xHash) == 7);
    YAH_DICT *reordered = yahParseJsonString("{\"b\":8,\"a\":{\"x\":5.0},\"c\":2}");
    assert(reordered && yahSyncDictDeep(reordered, b) == 0);
    assert(b->count == 3 && yahWorldGetEntity(b, "a") == bChild && bChild->count == 1);
    assert(yahDictSetFloat(b, yahHashString("a"), 1) == 0);
    yahFreeDict(reordered);
    yahFreeDict(a);
    yahFreeDict(b);
}
static void testParser(void)
{
    assert(!yahParseJsonString("{\"a\":{\"b\":1}"));
    assert(!yahParseJsonString("{\"a\":[1,]}"));
    assert(!yahParseJsonString("{} trailing"));
    assert(!yahParseJsonString("{\"a\":01}"));
    assert(!yahParseJsonString("{\"a\":\"\\uD800\"}"));
    YAH_DICT *root = yahParseJsonString("{\"\\u0078\":1e1,\"wireframe\":1,\"yes\":true,\"empty\":[],\"nil\":null,\"vertices\":[[1,2,3,4],[5,6,7,8]]}");
    assert(root && *yahDictGetFloat(root, xHash) == 10);
    assert(*yahDictGetInt(root, yahHashString("wireframe")) == 1);
    assert(*yahDictGetInt(root, yahHashString("yes")) == 1);
    int count = -1;
    YAH_VALUE *vertices = yahDictGetArray(root, yahHashString("vertices"), &count);
    assert(vertices && count == 2 && vertices[1].type == YAH_TYPE_VEC4 && vertices[1].data.vec[2] == 7);
    yahDictGetArray(root, yahHashString("empty"), &count);
    assert(count == 0);
    yahFreeDict(root);
    root = yahParseJsonString("\xef\xbb\xbf{\r\n\"x\":1.5\r\n}");
    assert(root && yahDictNumber(root, xHash, 0) == 1.5f);
    yahFreeDict(root);
    assert(!yahParseJsonString("\xef\xbb"));
}
static void testTick(void)
{
    YAH_DICT *root = yahParseJsonString("{\"player\":{\"x\":0.0,\"y\":0,\"size\":2,\"radius\":1,\"vx\":3.0},\"other\":{\"x\":1.0,\"y\":0,\"width\":2,\"height\":2,\"radius\":1}}");
    YAH_VTABLE *vt = yahCreateVTable(1);
    assert(root && vt);
    assert(!yahVTableRegister(vt, "inspect", inspect));
    yahRegisterBaseActions(vt);
    YAH_DICT *player = yahWorldGetEntity(root, "player"), *other = yahWorldGetEntity(root, "other");
    assert(yahPhysicsCheckAABB(player, other) && yahPhysicsCheckCircle(player, other));
    assert(!yahPhysicsCheckCircle(player, NULL));
    YAH_GAME_LOOP *loop = yahCreateGameLoop(root, vt, 2);
    assert(loop);
    assert(!yahGameLoopQueueFloat(loop, playerHash, xHash, 5));
    assert(!yahGameLoopQueueFloat(loop, playerHash, xHash, 9));
    assert(!yahGameLoopQueueHash(loop, playerHash, yahHashString("action"), yahHashString("inspect")));
    float vec[4] = {1,2,3,4};
    assert(!yahGameLoopQueueVec4(loop, playerHash, yahHashString("color"), vec));
    vec[0] = 0;
    assert(!yahGameLoopQueueInt(loop, playerHash, yahHashString("wireframe"), 1));
    yahGameLoopTick(loop, 0.25f);
    assert(loop->commandQueue.count == 5 && *yahDictGetFloat(player, xHash) == 0);
    yahGameLoopTick(loop, 0.25f);
    assert(!loop->lastError && !loop->commandQueue.count);
    player = yahWorldGetEntity(loop->currentWorld, "player");
    assert(*yahDictGetFloat(player, xHash) == 10);
    assert(*yahDictGetFloat(yahWorldGetEntity(loop->nextWorld, "player"), xHash) == 0);
    assert(yahDictGetVec4(player, yahHashString("color"))[0] == 1);
    assert(*yahDictGetInt(player, yahHashString("wireframe")) == 1);
    assert(!yahPhysicsCheckAABB(player, yahWorldGetEntity(loop->currentWorld, "other")));
    assert(!yahGameLoopQueueHash(loop, playerHash, yahHashString("action"), yahHashString("move_2d")));
    for (int i = 1; i < YAH_COMMAND_CAPACITY; i++)
    {
        assert(!yahGameLoopQueueInt(loop, playerHash, yahHashString("wireframe"), i));
    }
    assert(yahGameLoopQueueInt(loop, playerHash, yahHashString("wireframe"), 0) == -1);
    yahGameLoopTick(loop, 1.0f);
    assert(*yahDictGetFloat(yahWorldGetEntity(loop->currentWorld, "player"), xHash) == 13);
    yahFreeGameLoop(loop);
    yahFreeVTable(vt);
}
int main(void)
{
    xHash = yahHashString("x");
    playerHash = yahHashString("player");
    assert(yahHashString("hello") == 0x4f9f2cabu);
    testMemory();
    testParser();
    testTick();
    puts("core: OK");
    return 0;
}
