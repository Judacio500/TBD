/* 1. Join -> Bind a UUID to a server-owned entity cloned from player.
 * 2. Input -> Validate state controls, sequence and membership.
 * 3. Step -> Queue velocity changes; YAHAIRA applies them at the boundary.
 * 4. Leave -> Remove the entity; acknowledge only after a successful step.
 * Demo only: move_x/move_y in [-1,1], speed 2, up to 16 players.
 */
#include "game_adapter.h"
#include "serializer.h"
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
static SDK_FLOW reject(const SDK_MESSAGE *m, const char *text)
{
    return protocolError(m->id, "INVALID_PAYLOAD", text, false) == IPC_OK
        ? SDK_CONTINUE : SDK_STOP_ERROR;
}
static SDK_FLOW engineFailure(const SDK_MESSAGE *m)
{
    protocolError(m->id, "ENGINE_FAILED", "Game operation failed", true);
    return SDK_STOP_ERROR;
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
static bool readPlayer(const SDK_MESSAGE *m, const char **id)
{
    return jsonGetString(m->payload, "player_id", id) && jsonIsUuid(*id);
}
bool gameStep(SDK_RUNTIME *runtime)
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
    return runtimeStep(runtime);
}
SDK_FLOW gameJoin(SDK_RUNTIME *runtime, const SDK_MESSAGE *m)
{
    const char *id;
    if(!runtime->loop || !readPlayer(m, &id) || findPlayer(id))
    {
        return reject(m, "Invalid or duplicate player");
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
        return reject(m, "No slot or entity hash collision");
    }
    if(!playerTemplate)
    {
        YAH_DICT *source = yahWorldGetEntity(runtime->loop->currentWorld, "player");
        if(!source || !yahDictGetFloat(source, yahHashString("x")) ||
           !yahDictGetFloat(source, yahHashString("y")))
        {
            return reject(m, "Demo requires a player template with float x/y");
        }
        playerTemplate = yahCloneDict(source);
        if(!playerTemplate || yahGameLoopQueueDestroy(runtime->loop, yahHashString("player")))
        {
            return engineFailure(m);
        }
    }
    if(yahGameLoopQueueSpawn(runtime->loop, hash, playerTemplate))
    {
        return engineFailure(m);
    }
    *p = (PLAYER){.entity = hash};
    memcpy(p->id, id, 37);
    if(!gameStep(runtime))
    {
        return engineFailure(m);
    }
    runtime->seq++;
    cJSON *payload = cJSON_CreateObject();
    cJSON *snapshot = serializerSnapshot(runtime);
    if(!payload || !snapshot || !cJSON_AddStringToObject(payload, "player_id", id) ||
       !cJSON_AddItemToObject(payload, "snapshot", snapshot))
    {
        cJSON_Delete(snapshot);
        cJSON_Delete(payload);
        return engineFailure(m);
    }
    return protocolSend("player_joined", m->id, payload) == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
}
SDK_FLOW gameLeave(SDK_RUNTIME *runtime, const SDK_MESSAGE *m)
{
    const char *id;
    if(!runtime->loop || !readPlayer(m, &id))
    {
        return reject(m, "Invalid player");
    }
    PLAYER *p = findPlayer(id);
    if(!p)
    {
        return reject(m, "Unknown player");
    }
    if(yahGameLoopQueueDestroy(runtime->loop, p->entity))
    {
        return engineFailure(m);
    }
    *p = (PLAYER){0};
    if(!gameStep(runtime))
    {
        return engineFailure(m);
    }
    cJSON *payload = cJSON_CreateObject();
    if(!payload || !cJSON_AddStringToObject(payload, "player_id", id))
    {
        cJSON_Delete(payload);
        return engineFailure(m);
    }
    return protocolSend("player_left", m->id, payload) == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
}
SDK_FLOW gameInput(SDK_RUNTIME *runtime, const SDK_MESSAGE *m)
{
    const char *id, *mode;
    uint64_t seq;
    const cJSON *controls = jsonGetObject(m->payload, "controls");
    if(!runtime->loop || !readPlayer(m, &id) ||
       !jsonGetSeq(m->payload, "input_seq", &seq) ||
       !jsonGetString(m->payload, "mode", &mode) || strcmp(mode, "state") || !controls)
    {
        return reject(m, "Unsupported or invalid demo input");
    }
    PLAYER *p = findPlayer(id);
    const cJSON *x = cJSON_GetObjectItemCaseSensitive(controls, "move_x");
    const cJSON *y = cJSON_GetObjectItemCaseSensitive(controls, "move_y");
    if(!p || !cJSON_IsNumber(x) || !cJSON_IsNumber(y) ||
       !isfinite(x->valuedouble) || !isfinite(y->valuedouble) ||
       fabs(x->valuedouble) > 1 || fabs(y->valuedouble) > 1)
    {
        return reject(m, "Invalid player or movement controls");
    }
    if(p->hasSeq && seq <= p->seq)
    {
        return SDK_CONTINUE; /* Replaced state, not a reliable event. */
    }
    p->seq = seq;
    p->hasSeq = true;
    p->lastInput = sdkNowNs();
    p->x = (float)x->valuedouble;
    p->y = (float)y->valuedouble;
    return SDK_CONTINUE;
}
void gameDestroy(void)
{
    yahFreeDict(playerTemplate);
    playerTemplate = NULL;
    memset(players, 0, sizeof(players));
}
