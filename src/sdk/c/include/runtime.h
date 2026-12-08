#ifndef SDK_RUNTIME_H
#define SDK_RUNTIME_H
#include <stdbool.h>
#include <stdint.h>
#include "yah.h"
#include "json_utils.h"

typedef struct
{
    YAH_GAME_LOOP *loop;
    YAH_VTABLE *vtable;
    char roomId[37];
    int tickRate;
    int snapshotRate;
    uint64_t tick;
    uint64_t seq;
} SDK_RUNTIME;

typedef struct
{
    const char *roomId; /* Borrowed from the decoded message. */
    const char *scene;  /* Borrowed for the duration of runtimeStart only. */
    int tickRate;
    int snapshotRate;
} SDK_INIT;

/* Success: runtime owns the loop and VTable. Failure: runtime remains empty. */
bool runtimeStart(SDK_RUNTIME *runtime, const SDK_INIT *init);
/* One fixed step on the owner thread; false on engine failure. */
bool runtimeStep(SDK_RUNTIME *runtime);
/* Safe on an empty runtime; release owned objects exactly once. */
void runtimeDestroy(SDK_RUNTIME *runtime);
#endif
