/* PROVIDED: Test only the completed foundation, not the student's TODOs. */
#include "protocol.h"
#include <assert.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

int main(void)
{
    assert(ipcValidUtf8("ASCII"));
    assert(ipcValidUtf8("\xc3\xa9"));
    assert(!ipcValidUtf8("\xc0\x80"));
    assert(!ipcValidUtf8("\xf0\x9f"));
    assert(!jsonParseObject("{\"x\":1,\"x\":2}"));
    assert(!jsonParseObject("{\"x\":1,\"\\u0078\":2}"));
    assert(!jsonParseObject("{\"x\":01}"));
    assert(!jsonParseObject("{\"x\":1.}"));
    assert(!jsonParseObject("{\"x\":1e999}"));
    assert(!jsonParseObject("{\"x\":\"\\u0000\"}"));
    assert(!jsonParseObject("{}{}"));
    SDK_MESSAGE m;
    assert(protocolDecode("{\"version\":2,\"type\":\"init\",\"id\":\"r1\",\"payload\":{}}", &m) == SDK_UNSUPPORTED_VERSION);
    protocolRelease(&m);
    assert(protocolDecode("{\"version\":1,\"type\":\"init\",\"payload\":{}}", &m) == SDK_INVALID_PAYLOAD);
    protocolRelease(&m);
    const char *frame = "{\"version\":1,\"type\":\"init\",\"id\":\"r1\",\"payload\":{"
        "\"room_id\":\"00000000-0000-4000-8000-000000000001\","
        "\"game_id\":\"00000000-0000-4000-8000-000000000002\","
        "\"world_id\":\"00000000-0000-4000-8000-000000000003\","
        "\"game_version\":\"1.0.0\",\"tick_rate\":60,\"snapshot_rate\":20,"
        "\"sc\\u0065ne\":{\"player\":{\"x\":0.0,\"vx\":2e0,\"health\":100}}}}";
    assert(protocolDecode(frame, &m) == SDK_DECODE_OK);
    SDK_INIT init;
    char *scene;
    assert(protocolReadInit(&m, &init, &scene));
    assert(strcmp(scene, "{\"player\":{\"x\":0.0,\"vx\":2e0,\"health\":100}}") == 0);
    /* Engine parser linkage and original number types, not runtime lifecycle. */
    YAH_DICT *world = yahParseJsonString(scene);
    assert(world);
    YAH_DICT *player = yahWorldGetEntity(world, "player");
    assert(player);
    assert(yahDictGetFloat(player, yahHashString("x")));
    assert(yahDictGetFloat(player, yahHashString("vx")));
    assert(yahDictGetInt(player, yahHashString("health")));
    yahFreeDict(world);
    free(scene);
    protocolRelease(&m);
    SDK_RUNTIME runtime = {0};
    runtimeDestroy(&runtime);
    puts("Foundation checks passed.");
    return 0;
}
