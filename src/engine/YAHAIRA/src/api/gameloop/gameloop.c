#include "gameloop.h"
#include <stdlib.h>
#include <math.h>
#include <string.h>
static _Thread_local YAH_GAME_LOOP *activeLoop;
YAH_GAME_LOOP *yahCreateGameLoop(YAH_DICT *initialWorld, YAH_VTABLE *vt, float targetFPS)
{
    if (!initialWorld || !vt)
    {
        return NULL;
    }
    YAH_GAME_LOOP *loop = calloc(1, sizeof(*loop));
    if (!loop)
    {
        return NULL;
    }
    loop->nextWorld = yahCloneDict(initialWorld);
    loop->physics = yahCreatePhysics();
    if (!loop->nextWorld || !loop->physics)
    {
        yahFreeDict(loop->nextWorld);
        yahFreePhysics(loop->physics);
        free(loop);
        return NULL;
    }
    loop->currentWorld = initialWorld;
    loop->vtable = vt;
    loop->targetFPS = isfinite(targetFPS) && targetFPS > 0.0f ? targetFPS : 60.0f;
    loop->fixedDeltaTime = 1.0f / loop->targetFPS;
    if (!isfinite(loop->fixedDeltaTime) || loop->fixedDeltaTime <= 0.0f)
    {
        loop->targetFPS = 60.0f;
        loop->fixedDeltaTime = 1.0f / 60.0f;
    }
    return loop;
}
static int enqueue(YAH_GAME_LOOP *loop, YAH_COMMAND_TYPE type, uint32_t entityHash, uint32_t keyHash, YAH_VALUE value)
{
    if (!loop || loop->commandQueue.count >= YAH_COMMAND_CAPACITY)
    {
        return -1;
    }
    loop->commandQueue.items[loop->commandQueue.count++] = (YAH_COMMAND){type, entityHash, keyHash, value};
    return 0;
}
int yahGameLoopQueueFloat(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, float val)
{
    return enqueue(loop, YAH_CMD_SET_FLOAT, entityHash, keyHash, yahValueFromFloat(val));
}
int yahGameLoopQueueInt(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, int val)
{
    return enqueue(loop, YAH_CMD_SET_INT, entityHash, keyHash, yahValueFromInt(val));
}
int yahGameLoopQueueVec4(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, const float vec[4])
{
    return vec ? enqueue(loop, YAH_CMD_SET_VEC4, entityHash, keyHash, yahValueFromVec4(vec)) : -1;
}
int yahGameLoopQueueHash(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, uint32_t hashVal)
{
    return enqueue(loop, YAH_CMD_SET_HASH, entityHash, keyHash, yahValueFromHash(hashVal));
}
static int enqueueCopy(YAH_GAME_LOOP *loop, YAH_COMMAND_TYPE type, uint32_t entityHash, uint32_t keyHash, const YAH_VALUE *value)
{
    YAH_VALUE copy = {0};
    if (!loop || loop->commandQueue.count >= YAH_COMMAND_CAPACITY || yahCloneValue(value, &copy))
    {
        return -1;
    }
    if (enqueue(loop, type, entityHash, keyHash, copy))
    {
        yahFreeValue(&copy);
        return -1;
    }
    return 0;
}
int yahGameLoopQueueValue(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, const YAH_VALUE *value)
{
    return enqueueCopy(loop, YAH_CMD_SET_VALUE, entityHash, keyHash, value);
}
int yahGameLoopQueueWorldValue(YAH_GAME_LOOP *loop, uint32_t keyHash, const YAH_VALUE *value)
{
    return enqueueCopy(loop, YAH_CMD_SET_WORLD, 0, keyHash, value);
}
int yahGameLoopQueueSpawn(YAH_GAME_LOOP *loop, uint32_t entityHash, const YAH_DICT *entity)
{
    if (!entity)
    {
        return -1;
    }
    YAH_VALUE value = yahValueFromDict((YAH_DICT *)entity);
    return enqueueCopy(loop, YAH_CMD_SPAWN, entityHash, 0, &value);
}
int yahGameLoopQueueDestroy(YAH_GAME_LOOP *loop, uint32_t entityHash)
{
    return enqueue(loop, YAH_CMD_DESTROY, entityHash, 0, (YAH_VALUE){0});
}
int yahGameLoopQueueRemove(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash)
{
    return enqueue(loop, YAH_CMD_REMOVE, entityHash, keyHash, (YAH_VALUE){0});
}
int yahGameLoopSetPaused(YAH_GAME_LOOP *loop, int paused)
{
    YAH_VALUE value = yahValueFromInt(paused != 0);
    return yahGameLoopQueueWorldValue(loop, yahHashString("paused"), &value);
}
int yahGameLoopIsPaused(YAH_GAME_LOOP *loop)
{
    return loop && yahDictInteger(loop->currentWorld, yahHashString("paused"), 0);
}
YAH_GAME_LOOP *yahGameLoopActive(void)
{
    return activeLoop;
}
YAH_DICT *yahGameLoopSnapshot(YAH_GAME_LOOP *loop)
{
    return loop ? yahCloneDict(loop->currentWorld) : NULL;
}
static int setCopy(YAH_DICT *dict, uint32_t keyHash, const YAH_VALUE *value)
{
    YAH_VALUE copy = {0};
    if (yahCloneValue(value, &copy) || yahDictSet(dict, keyHash, copy))
    {
        yahFreeValue(&copy);
        return -1;
    }
    return 0;
}
static int flushCommands(YAH_GAME_LOOP *loop, int count)
{
    for (int i = 0; i < count; i++)
    {
        YAH_COMMAND *cmd = &loop->commandQueue.items[i];
        YAH_DICT *entity = yahDictGetDict(loop->nextWorld, cmd->entityHash);
        if (cmd->type == YAH_CMD_DESTROY)
        {
            if (entity)
            {
                yahDictRemove(loop->nextWorld, cmd->entityHash);
            }
        }
        else if (cmd->type == YAH_CMD_SPAWN)
        {
            if (!yahDictHas(loop->nextWorld, cmd->entityHash) && setCopy(loop->nextWorld, cmd->entityHash, &cmd->value))
            {
                return -1;
            }
        }
        else if (cmd->type == YAH_CMD_SET_WORLD)
        {
            if (setCopy(loop->nextWorld, cmd->keyHash, &cmd->value))
            {
                return -1;
            }
        }
        else if (entity && cmd->type == YAH_CMD_REMOVE)
        {
            yahDictRemove(entity, cmd->keyHash);
        }
        else if (entity && setCopy(entity, cmd->keyHash, &cmd->value))
        {
            return -1;
        }
    }
    return 0;
}
static void consumeCommands(YAH_GAME_LOOP *loop, int count)
{
    for (int i = 0; i < count; i++)
    {
        yahFreeValue(&loop->commandQueue.items[i].value);
    }
    loop->commandQueue.count -= count;
    memmove(loop->commandQueue.items, loop->commandQueue.items + count,
        (size_t)loop->commandQueue.count * sizeof(YAH_COMMAND));
}
void yahGameLoopSwapBuffers(YAH_GAME_LOOP *loop)
{
    if (loop)
    {
        YAH_DICT *temp = loop->currentWorld;
        loop->currentWorld = loop->nextWorld;
        loop->nextWorld = temp;
    }
}
void yahGameLoopTick(YAH_GAME_LOOP *loop, float realDeltaTime)
{
    if (!loop || loop->ticking)
    {
        return;
    }
    if (!isfinite(realDeltaTime) || realDeltaTime < 0.0f || !isfinite(loop->accumulator + realDeltaTime))
    {
        loop->lastError = -1;
        return;
    }
    static _Thread_local uint32_t worldAction, paused;
    if (!worldAction)
    {
        worldAction = yahHashString("world_action");
        paused = yahHashString("paused");
    }
    loop->lastError = 0;
    loop->accumulator += realDeltaTime;
    loop->ticking = 1;
    YAH_GAME_LOOP *previous = activeLoop;
    activeLoop = loop;
    int steps = 0;
    while (loop->accumulator >= loop->fixedDeltaTime && steps++ < YAH_MAX_STEPS_PER_TICK)
    {
        int count = loop->commandQueue.count;
        int error = yahSyncDictDeep(loop->currentWorld, loop->nextWorld) || flushCommands(loop, count) ||
            yahVTableDispatchProperty(loop->vtable, loop->currentWorld, loop->nextWorld, worldAction, loop->fixedDeltaTime);
        if (!error && !yahDictInteger(loop->nextWorld, paused, 0))
        {
            error = yahVTableDispatchEntities(loop->vtable, loop->currentWorld, loop->nextWorld, loop->fixedDeltaTime) ||
                yahPhysicsStep(loop->physics, loop->vtable, loop->currentWorld, loop->nextWorld, loop->fixedDeltaTime);
        }
        if (error)
        {
            while (loop->commandQueue.count > count)
            {
                yahFreeValue(&loop->commandQueue.items[--loop->commandQueue.count].value);
            }
            loop->lastError = -1;
            break;
        }
        consumeCommands(loop, count);
        yahGameLoopSwapBuffers(loop);
        loop->accumulator -= loop->fixedDeltaTime;
    }
    activeLoop = previous;
    loop->ticking = 0;
}
void yahFreeGameLoop(YAH_GAME_LOOP *loop)
{
    if (loop)
    {
        consumeCommands(loop, loop->commandQueue.count);
        yahFreePhysics(loop->physics);
        yahFreeDict(loop->currentWorld);
        yahFreeDict(loop->nextWorld);
        free(loop);
    }
}
