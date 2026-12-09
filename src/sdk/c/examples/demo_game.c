/* 1. Join -> Bind a UUID to a server-owned entity cloned from player.
 * 2. Input -> Validate state controls, sequence and membership.
 * 3. Step -> Queue velocity changes; YAHAIRA applies them at the boundary.
 * 4. Leave -> Remove the entity; acknowledge only after a successful step.
 * Demo only: move_x/move_y in [-1,1], speed 2, up to 16 players.
 */
#include "game_adapter.h"
#include "async.h"
#include <math.h>
#include <string.h>
#define MAX_PLAYERS 16
#define INPUT_TIMEOUT UINT64_C(500000000)
typedef struct
{
    char id[37];
    uint32_t entity;
    uint64_t seq, lastInput;
    float x, y;
    bool hasSeq;
} PLAYER;
static PLAYER players[MAX_PLAYERS];
static YAH_DICT *playerTemplate;
static PLAYER *findPlayer(const char *id)
{
    for(int i = 0; i < MAX_PLAYERS; i++)
    {
        if(players[i].id[0] && !strcmp(players[i].id, id))
        {
            return &players[i];
        }
    }
    return NULL;
}
static uint32_t entityHash(const char *id)
{
    char name[44] = "player_";
    for(int i = 0; i < 36; i++)
    {
        name[7 + i] = id[i] == '-' ? '_' : id[i];
    }
    return yahHashString(name);
}
bool gameBeforeStep(SDK_RUNTIME *runtime)
{
    uint64_t now = sdkNowNs();
    for(int i = 0; i < MAX_PLAYERS; i++)
    {
        PLAYER *p = &players[i];
        if(!p->id[0])
        {
            continue;
        }
        if(!p->hasSeq || now - p->lastInput >= INPUT_TIMEOUT)
        {
            p->x = p->y = 0;
        }
        if(yahGameLoopQueueFloat(runtime->loop, p->entity, yahHashString("vx"), 2 * p->x) ||
           yahGameLoopQueueFloat(runtime->loop, p->entity, yahHashString("vy"), 2 * p->y))
        {
            return false;
        }
    }
    return true;
}
GAME_RESULT gameOnJoin(SDK_RUNTIME *runtime, const char *id)
{
    if(findPlayer(id))
    {
        return GAME_REJECT;
    }
    PLAYER *p = NULL;
    for(int i = 0; i < MAX_PLAYERS; i++)
    {
        if(!players[i].id[0])
        {
            p = &players[i];
            break;
        }
    }
    uint32_t hash = entityHash(id);
    if(!p || yahDictHas(runtime->loop->currentWorld, hash))
    {
        return GAME_REJECT;
    }
    if(!playerTemplate)
    {
        YAH_DICT *source = yahWorldGetEntity(runtime->loop->currentWorld, "player");
        if(!source || !yahDictGetFloat(source, yahHashString("x")) ||
           !yahDictGetFloat(source, yahHashString("y")))
        {
            return GAME_REJECT;
        }
        playerTemplate = yahCloneDict(source);
        if(!playerTemplate || yahGameLoopQueueDestroy(runtime->loop, yahHashString("player")))
        {
            return GAME_FATAL;
        }
    }
    if(yahGameLoopQueueSpawn(runtime->loop, hash, playerTemplate))
    {
        return GAME_FATAL;
    }
    *p = (PLAYER){.entity = hash};
    memcpy(p->id, id, 37);
    return GAME_ACCEPT;
}
GAME_RESULT gameOnLeave(SDK_RUNTIME *runtime, const char *id)
{
    PLAYER *p = findPlayer(id);
    if(!p)
    {
        return GAME_REJECT;
    }
    if(yahGameLoopQueueDestroy(runtime->loop, p->entity))
    {
        return GAME_FATAL;
    }
    *p = (PLAYER){0};
    return GAME_ACCEPT;
}
GAME_RESULT gameOnInput(SDK_RUNTIME *runtime, const char *id, uint64_t seq,
                        GAME_INPUT_MODE mode, const cJSON *controls)
{
    (void)runtime;
    if(mode != GAME_INPUT_STATE)
    {
        return GAME_REJECT;
    }
    PLAYER *p = findPlayer(id);
    const cJSON *x = cJSON_GetObjectItemCaseSensitive(controls, "move_x");
    const cJSON *y = cJSON_GetObjectItemCaseSensitive(controls, "move_y");
    if(!p || !cJSON_IsNumber(x) || !cJSON_IsNumber(y) ||
       !isfinite(x->valuedouble) || !isfinite(y->valuedouble) ||
       fabs(x->valuedouble) > 1 || fabs(y->valuedouble) > 1)
    {
        return GAME_REJECT;
    }
    if(p->hasSeq && seq <= p->seq)
    {
        return GAME_ACCEPT; /* Replaced state, not a reliable event. */
    }
    p->seq = seq;
    p->hasSeq = true;
    p->lastInput = sdkNowNs();
    p->x = (float)x->valuedouble;
    p->y = (float)y->valuedouble;
    return GAME_ACCEPT;
}
void gameOnDestroy(void)
{
    yahFreeDict(playerTemplate);
    playerTemplate = NULL;
    memset(players, 0, sizeof(players));
}

bool gameOnStart(SDK_RUNTIME *runtime, const cJSON *initPayload)
{
    (void)runtime;
    (void)initPayload;
    return true;
}

bool gameAfterStep(SDK_RUNTIME *runtime)
{
    (void)runtime;
    return true;
}

bool gameProjectWorld(const SDK_RUNTIME *runtime, YAH_DICT *copy)
{
    (void)runtime;
    (void)copy;
    return true; /* All demo properties are public. */
}
