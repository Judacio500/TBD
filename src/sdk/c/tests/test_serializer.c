#include "serializer.h"
#include <assert.h>
#include <math.h>
#include <stdio.h>
#include <string.h>

static const cJSON *field(const cJSON *object, const char *key)
{
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(object, key);
    assert(item);
    return item;
}

static const cJSON *entry(const cJSON *dict, uint32_t key)
{
    const cJSON *array = field(dict, "value");
    for(const cJSON *item = array->child; item; item = item->next)
    {
        if(field(item, "key")->valuedouble == (double)key)
        {
            return item;
        }
    }
    assert(0 && "missing key");
    return NULL;
}

static void expectType(const cJSON *node, const char *type)
{
    assert(strcmp(field(node, "type")->valuestring, type) == 0);
}

int main(void)
{
    SDK_RUNTIME runtime = {0};
    SDK_INIT init = {
        .roomId = "00000000-0000-4000-8000-000000000001",
        .scene = "{\"player\":{\"x\":0.0,\"y\":0.0,\"vx\":2.0,\"vy\":0.0,\"action\":\"move_2d\",\"health\":100,\"none\":null,\"position\":[1,2,3,4],\"items\":[1,2.5,\"foo\",null]}}",
        .tickRate = 60, .snapshotRate = 20
    };
    assert(runtimeStart(&runtime, &init));
    assert(!runtimeStart(&runtime, &init));
    cJSON *snapshot = serializerSnapshot(&runtime);
    assert(snapshot);
    assert(field(snapshot, "tick")->valuedouble == 0);
    assert(field(snapshot, "seq")->valuedouble == 0);
    assert(!strcmp(field(snapshot, "room_id")->valuestring, init.roomId));
    const cJSON *player = entry(field(snapshot, "world"), 748274432u);
    expectType(player, "dict");
    const cJSON *x = entry(player, 4245442695u);
    expectType(x, "float");
    assert(field(x, "value")->valuedouble == 0.0);
    const cJSON *action = entry(player, 3294899967u);
    expectType(action, "hash");
    assert(field(action, "value")->valuedouble == 213696455u);
    expectType(entry(player, yahHashString("health")), "int");
    const cJSON *nil = entry(player, yahHashString("none"));
    expectType(nil, "nil");
    assert(cJSON_IsNull(field(nil, "value")));
    expectType(entry(player, yahHashString("position")), "vec4");
    const cJSON *items = entry(player, yahHashString("items"));
    expectType(items, "array");
    const cJSON *first = field(items, "value")->child;
    expectType(first, "int");
    expectType(first->next, "float");
    expectType(first->next->next, "hash");
    expectType(first->next->next->next, "nil");
    for(int i = 0; i < 60; i++)
    {
        assert(runtimeStep(&runtime));
    }
    /* Previous snapshot is independent of the live engine. */
    assert(field(x, "value")->valuedouble == 0.0);
    cJSON_Delete(snapshot);
    runtime.seq = 20;
    snapshot = serializerSnapshot(&runtime);
    assert(snapshot);
    assert(field(snapshot, "tick")->valuedouble == 60);
    assert(field(snapshot, "seq")->valuedouble == 20);
    player = entry(field(snapshot, "world"), 748274432u);
    x = entry(player, 4245442695u);
    assert(fabs(field(x, "value")->valuedouble - 2.0) < 0.0001);
    cJSON_Delete(snapshot);
    runtime.seq = UINT64_C(9007199254740992);
    assert(!serializerSnapshot(&runtime));
    runtimeDestroy(&runtime);
    assert(!serializerSnapshot(&runtime));
    YAH_DICT *invalid = yahCreateDict(2);
    assert(invalid);
    assert(yahDictSetFloat(invalid, UINT32_MAX, INFINITY) == 0);
    assert(!serializerWorld(invalid));
    yahFreeDict(invalid);
    puts("Serializer checks passed (7 types, 60 ticks, x approximately 2.0).");
    return 0;
}
