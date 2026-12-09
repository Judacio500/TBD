/* 1. Launch -> Start independent stdin/stdout workers.
 * 2. Schedule -> Main owns the engine and a monotonic fixed-step clock.
 * 3. Apply -> Dispatch queued commands at a tick boundary.
 * 4. Advance -> One completed engine step per scheduled tick.
 * 5. Publish -> Accumulate snapshot frequency independently of tick frequency.
 * 6. Stop -> Drain reliable output and release engine-owned resources.
 */
#include "protocol.h"
#include "serializer.h"
#include "async.h"
#include "game_adapter.h"
#include <stdio.h>
#include <stdlib.h>
#define MAX_COMMANDS_PER_STEP 64
static SDK_FLOW dispatchFrame(SDK_RUNTIME *runtime, IPC_STATUS status, char *frame)
{
    if(status == IPC_EOF)
    {
        return runtime->loop ? SDK_STOP_ERROR : SDK_STOP_OK;
    }
    if(status != IPC_OK)
    {
        bool fatal = status == IPC_TRUNCATED || status == IPC_IO_ERROR;
        const char *code = status == IPC_TOO_LARGE ? "FRAME_TOO_LARGE" : "BAD_JSON";
        if(status == IPC_IO_ERROR || protocolError(NULL, code, "Invalid IPC frame", fatal) != IPC_OK || fatal)
        {
            return SDK_STOP_ERROR;
        }
        return SDK_CONTINUE;
    }
    SDK_MESSAGE message;
    SDK_DECODE decoded = protocolDecode(frame, &message);
    SDK_FLOW flow = SDK_CONTINUE;
    if(decoded != SDK_DECODE_OK)
    {
        bool fatal = decoded == SDK_UNSUPPORTED_VERSION;
        const char *code = fatal ? "UNSUPPORTED_VERSION" :
            decoded == SDK_BAD_JSON ? "BAD_JSON" : "INVALID_PAYLOAD";
        if(protocolError(message.id, code, "Invalid protocol envelope", fatal) != IPC_OK || fatal)
        {
            flow = SDK_STOP_ERROR;
        }
    }
    else
    {
        flow = protocolDispatch(runtime, &message);
    }
    protocolRelease(&message);
    return flow;
}
static SDK_FLOW receiveCommands(SDK_RUNTIME *runtime, bool active)
{
    for(int i = 0; i < MAX_COMMANDS_PER_STEP; i++)
    {
        IPC_STATUS status;
        char *frame;
        if(!asyncReceive(&status, &frame))
        {
            break;
        }
        uint64_t tick = runtime->tick;
        SDK_FLOW flow = dispatchFrame(runtime, status, frame);
        free(frame);
        if(flow != SDK_CONTINUE)
        {
            return flow;
        }
        /* init starts the clock; join/leave consume one scheduled step. */
        if((!active && runtime->loop) || runtime->tick != tick)
        {
            break;
        }
    }
    return SDK_CONTINUE;
}
static bool publish(SDK_RUNTIME *runtime)
{
    runtime->seq++;
    cJSON *snapshot = serializerSnapshot(runtime);
    if(!snapshot)
    {
        protocolError(NULL, "ENGINE_FAILED", "Could not serialize snapshot", true);
        return false;
    }
    IPC_STATUS status = protocolSend("snapshot", NULL, snapshot);
    if(status == IPC_TOO_LARGE)
    {
        protocolError(NULL, "WORLD_TOO_LARGE", "Snapshot exceeds frame limit", true);
    }
    return status == IPC_OK;
}
int main(void)
{
    if(!ipcInit() || !asyncStart())
    {
        return 1;
    }
    SDK_RUNTIME runtime = {0};
    SDK_FLOW flow = SDK_CONTINUE;
    uint64_t nextTick = 0, period = 0;
    unsigned snapshotPhase = 0;
    fprintf(stderr, "[SDK] Asynchronous runtime started\n");
    while(flow == SDK_CONTINUE)
    {
        if(!asyncHealthy())
        {
            fprintf(stderr, "[SDK] Output failed or stalled\n");
            flow = SDK_STOP_ERROR;
            break;
        }
        if(!runtime.loop)
        {
            flow = receiveCommands(&runtime, false);
            if(runtime.loop)
            {
                period = UINT64_C(1000000000) / (unsigned)runtime.tickRate;
                nextTick = sdkNowNs() + period;
            }
            else
            {
                sdkSleepMs(1);
            }
            continue;
        }
        uint64_t now = sdkNowNs();
        if(now < nextTick)
        {
            sdkSleepMs(1);
            continue;
        }
        uint64_t before = runtime.tick;
        flow = receiveCommands(&runtime, true);
        if(flow != SDK_CONTINUE)
        {
            break;
        }
        if(runtime.tick == before && !gameStep(&runtime))
        {
            protocolError(NULL, "ENGINE_FAILED", "Simulation step failed", true);
            flow = SDK_STOP_ERROR;
            break;
        }
        snapshotPhase += (unsigned)runtime.snapshotRate;
        if(snapshotPhase >= (unsigned)runtime.tickRate)
        {
            snapshotPhase -= (unsigned)runtime.tickRate;
            if(!publish(&runtime))
            {
                flow = SDK_STOP_ERROR;
                break;
            }
        }
        nextTick += period;
        /* Bound catch-up after a long scheduling delay. No invented ticks. */
        now = sdkNowNs();
        if(now > nextTick && now - nextTick > 4 * period)
        {
            nextTick = now + period;
        }
    }
    gameDestroy();
    runtimeDestroy(&runtime);
    bool drained = asyncDrain();
    /* Reader may still be blocked on stdin. OS reclaims process-scoped queues;
     * all engine resources are already freed and stdout has been flushed. */
    _Exit(flow == SDK_STOP_OK && drained ? 0 : 1);
}
