#include "runtime.h"
#include <string.h>

bool runtimeStart(SDK_RUNTIME *runtime, const SDK_INIT *init)
{
    if (!runtime || !init || runtime->loop || runtime->vtable) 
        return false;

     YAH_DICT *world = yahParseJsonString(init->scene);

     if(!world)
     {
        return false;
     }

     YAH_VTABLE *vt = yahCreateVTable(10);

    if(!vt)
    {
        yahFreeDict(world);
        return false;
    }

     int statusVt = yahRegisterActions(vt);

    if(statusVt<0)
    {
        yahFreeDict(world);
        yahFreeVTable(vt);
        return false;
    }
    
    runtime->loop = yahCreateGameLoop(world, vt, (float)init->tickRate);

    if(!runtime->loop)
    {
        yahFreeDict(world);
        yahFreeVTable(vt);
        return false;
    }

    runtime->vtable = vt;
    memcpy(runtime->roomId, init->roomId, strlen(init->roomId) + 1);
    runtime->tickRate = init->tickRate;
    runtime->snapshotRate = init->snapshotRate;
    runtime->tick = 0;
    runtime->seq = 0;
    
    return true;
}

bool runtimeStep(SDK_RUNTIME *runtime)
{
    if (!runtime || !runtime->loop) 
        return false;

    yahGameLoopTick(runtime->loop, runtime->loop->fixedDeltaTime);

    if(runtime->loop->lastError<0)
        return false;

    runtime->tick++;

    return true;
}

void runtimeDestroy(SDK_RUNTIME *runtime)
{
    if (!runtime) return;
    /* PROVIDED: Both destructors accept NULL; loop borrows VTable. */
    yahFreeGameLoop(runtime->loop);
    yahFreeVTable(runtime->vtable);
    memset(runtime, 0, sizeof(*runtime));
}
