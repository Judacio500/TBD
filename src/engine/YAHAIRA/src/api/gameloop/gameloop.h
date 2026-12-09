#ifndef YAH_GAMELOOP_H
#define YAH_GAMELOOP_H
#include "../ecs/yah_vtable.h"
#include "../physics/yah_physics.h"
#define YAH_COMMAND_CAPACITY 1024
#define YAH_MAX_STEPS_PER_TICK 256
typedef enum
{
    YAH_CMD_SET_FLOAT, YAH_CMD_SET_INT, YAH_CMD_SET_VEC4, YAH_CMD_SET_HASH,
    YAH_CMD_SET_VALUE, YAH_CMD_SET_WORLD, YAH_CMD_SPAWN, YAH_CMD_DESTROY, YAH_CMD_REMOVE
} YAH_COMMAND_TYPE;
typedef struct
{
    YAH_COMMAND_TYPE type;
    uint32_t entityHash;
    uint32_t keyHash;
    YAH_VALUE value;
} YAH_COMMAND;
typedef struct
{
    YAH_COMMAND items[YAH_COMMAND_CAPACITY];
    int count;
} YAH_COMMAND_QUEUE;
typedef struct
{
    YAH_DICT *currentWorld;
    YAH_DICT *nextWorld;
    YAH_VTABLE *vtable;
    float targetFPS;
    float fixedDeltaTime;
    float accumulator;
    YAH_COMMAND_QUEUE commandQueue;
    int lastError;
    YAH_PHYSICS *physics;
    int ticking;
} YAH_GAME_LOOP;
YAH_GAME_LOOP *yahCreateGameLoop(YAH_DICT *initialWorld, YAH_VTABLE *vt, float targetFPS);
int yahGameLoopQueueFloat(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, float val);
int yahGameLoopQueueInt(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, int val);
int yahGameLoopQueueVec4(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, const float vec[4]);
int yahGameLoopQueueHash(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, uint32_t hashVal);
int yahGameLoopQueueValue(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash, const YAH_VALUE *value);
int yahGameLoopQueueWorldValue(YAH_GAME_LOOP *loop, uint32_t keyHash, const YAH_VALUE *value);
int yahGameLoopQueueSpawn(YAH_GAME_LOOP *loop, uint32_t entityHash, const YAH_DICT *entity);
int yahGameLoopQueueDestroy(YAH_GAME_LOOP *loop, uint32_t entityHash);
int yahGameLoopQueueRemove(YAH_GAME_LOOP *loop, uint32_t entityHash, uint32_t keyHash);
int yahGameLoopSetPaused(YAH_GAME_LOOP *loop, int paused);
int yahGameLoopIsPaused(YAH_GAME_LOOP *loop);
YAH_GAME_LOOP *yahGameLoopActive(void);
YAH_DICT *yahGameLoopSnapshot(YAH_GAME_LOOP *loop);
void yahGameLoopTick(YAH_GAME_LOOP *loop, float realDeltaTime);
void yahGameLoopSwapBuffers(YAH_GAME_LOOP *loop);
void yahFreeGameLoop(YAH_GAME_LOOP *loop);
#endif
