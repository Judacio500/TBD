/* Independent 3D fixture: tests the SDK boundary, not a production game. */
#include "game_adapter.h"
#include <string.h>

static char player[37];
static uint64_t lastSeq;
static bool hasSeq, pending;

bool gameOnStart(SDK_RUNTIME *runtime, const cJSON *initPayload)
{
    (void)initPayload;
    return yahWorldGetEntity(runtime->loop->currentWorld, "player") != NULL;
}
GAME_RESULT gameOnJoin(SDK_RUNTIME *runtime, const char *id)
{
    (void)runtime;
    if(player[0])
    {
        return GAME_REJECT;
    }
    memcpy(player, id, sizeof(player));
    return GAME_ACCEPT; /* Bind existing fixture entity. */
}
GAME_RESULT gameOnLeave(SDK_RUNTIME *runtime, const char *id)
{
    (void)runtime;
    if(strcmp(player, id))
    {
        return GAME_REJECT;
    }
    player[0] = '\0';
    hasSeq = false;
    return GAME_ACCEPT;
}
GAME_RESULT gameOnInput(SDK_RUNTIME *runtime, const char *id, uint64_t seq,
                        GAME_INPUT_MODE mode, const cJSON *controls)
{
    const char *action;
    if(strcmp(player, id) || mode != GAME_INPUT_EVENT ||
       !jsonGetString(controls, "action", &action) || strcmp(action, "move_z"))
    {
        return GAME_REJECT;
    }
    if(hasSeq && seq <= lastSeq)
    {
        return GAME_ACCEPT;
    }
    if(pending || hasSeq)
    {
        return GAME_REJECT; /* Fixture allows only one final action. */
    }
    if(yahGameLoopQueueFloat(runtime->loop, yahHashString("player"), yahHashString("vz"), 3.0f))
    {
        return GAME_FATAL;
    }
    lastSeq = seq;
    hasSeq = true;
    pending = true;
    return GAME_ACCEPT;
}
bool gameBeforeStep(SDK_RUNTIME *runtime)
{
    (void)runtime;
    return true;
}
bool gameAfterStep(SDK_RUNTIME *runtime)
{
    if(!pending)
    {
        return true;
    }
    pending = false;
    cJSON *data = cJSON_CreateObject();
    YAH_DICT *entity = yahWorldGetEntity(runtime->loop->currentWorld, "player");
    float *secret = entity ? yahDictGetFloat(entity, yahHashString("secret")) : NULL;
    if(!data || !secret || *secret != 42.0f || !cJSON_AddNumberToObject(data, "proof", 1))
    {
        cJSON_Delete(data);
        return false;
    }
    if(!gameEmitEvent(runtime, "00000000-0000-4000-8000-000000000099", "moved_z", data, true))
    {
        return false;
    }
    cJSON *results = cJSON_CreateArray();
    cJSON *result = cJSON_CreateObject();
    if(!results || !result || !cJSON_AddStringToObject(result, "player_id", player) ||
       !cJSON_AddNumberToObject(result, "score", 7) || !cJSON_AddItemToArray(results, result))
    {
        cJSON_Delete(result);
        cJSON_Delete(results);
        return false;
    }
    return gameEmitOver(runtime, results);
}
bool gameProjectWorld(const SDK_RUNTIME *runtime, YAH_DICT *copy)
{
    (void)runtime;
    YAH_DICT *entity = yahWorldGetEntity(copy, "player");
    if(entity && yahDictHas(entity, yahHashString("secret")))
    {
        return yahDictRemove(entity, yahHashString("secret")) == 1;
    }
    return true;
}
void gameOnDestroy(void)
{
    player[0] = '\0';
    hasSeq = pending = false;
}
