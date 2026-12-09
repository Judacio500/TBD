/* SDK boundary: validate common fields, delegate game policy, execute a step,
 * and acknowledge only after the operation has been applied. No game rules.
 */
#include "game_adapter.h"
#include "serializer.h"
#include <string.h>

#define MAX_SEQ UINT64_C(9007199254740991)
static bool overSent;

static SDK_FLOW reject(const SDK_MESSAGE *m, const char *text)
{
    return protocolError(m->id, "INVALID_PAYLOAD", text, false) == IPC_OK
        ? SDK_CONTINUE : SDK_STOP_ERROR;
}

static SDK_FLOW failure(const SDK_MESSAGE *m)
{
    protocolError(m->id, "ENGINE_FAILED", "Game operation failed", true);
    return SDK_STOP_ERROR;
}

static bool readPlayer(const SDK_RUNTIME *runtime, const SDK_MESSAGE *m, const char **id)
{
    return runtime->loop && jsonGetString(m->payload, "player_id", id) && jsonIsUuid(*id);
}

bool gameStep(SDK_RUNTIME *runtime)
{
    return gameBeforeStep(runtime) && runtimeStep(runtime) && gameAfterStep(runtime);
}

SDK_FLOW gameJoin(SDK_RUNTIME *runtime, const SDK_MESSAGE *m)
{
    const char *id;
    if(!readPlayer(runtime, m, &id))
    {
        return reject(m, "Invalid player or inactive room");
    }
    GAME_RESULT result = gameOnJoin(runtime, id);
    if(result == GAME_REJECT)
    {
        return reject(m, "Join rejected by game");
    }
    if(result != GAME_ACCEPT || !gameStep(runtime))
    {
        return failure(m);
    }
    runtime->seq++;
    cJSON *payload = cJSON_CreateObject();
    cJSON *snapshot = serializerSnapshot(runtime);
    if(!payload || !snapshot || !cJSON_AddStringToObject(payload, "player_id", id) ||
       !cJSON_AddItemToObject(payload, "snapshot", snapshot))
    {
        cJSON_Delete(snapshot);
        cJSON_Delete(payload);
        return failure(m);
    }
    return protocolSend("player_joined", m->id, payload) == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
}

SDK_FLOW gameLeave(SDK_RUNTIME *runtime, const SDK_MESSAGE *m)
{
    const char *id;
    if(!readPlayer(runtime, m, &id))
    {
        return reject(m, "Invalid player or inactive room");
    }
    GAME_RESULT result = gameOnLeave(runtime, id);
    if(result == GAME_REJECT)
    {
        return reject(m, "Leave rejected by game");
    }
    if(result != GAME_ACCEPT || !gameStep(runtime))
    {
        return failure(m);
    }
    cJSON *payload = cJSON_CreateObject();
    if(!payload || !cJSON_AddStringToObject(payload, "player_id", id))
    {
        cJSON_Delete(payload);
        return failure(m);
    }
    return protocolSend("player_left", m->id, payload) == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
}

SDK_FLOW gameInput(SDK_RUNTIME *runtime, const SDK_MESSAGE *m)
{
    const char *id, *mode;
    uint64_t seq;
    const cJSON *controls = jsonGetObject(m->payload, "controls");
    if(!readPlayer(runtime, m, &id) || !jsonGetSeq(m->payload, "input_seq", &seq) ||
       !jsonGetString(m->payload, "mode", &mode) || !controls ||
       (strcmp(mode, "state") && strcmp(mode, "event")))
    {
        return reject(m, "Invalid input envelope");
    }
    GAME_RESULT result = gameOnInput(runtime, id, seq,
        !strcmp(mode, "state") ? GAME_INPUT_STATE : GAME_INPUT_EVENT, controls);
    if(result == GAME_ACCEPT)
    {
        return SDK_CONTINUE;
    }
    if(result == GAME_REJECT)
    {
        return reject(m, "Input rejected by game");
    }
    return failure(m);
}

bool gameEmitEvent(const SDK_RUNTIME *runtime, const char *eventId,
                   const char *name, cJSON *data, bool isPublic)
{
    cJSON *payload = cJSON_CreateObject();
    if(!runtime || !runtime->loop || runtime->tick > MAX_SEQ ||
       !eventId || !jsonIsUuid(eventId) || !name || !*name || !cJSON_IsObject(data) ||
       !payload || !cJSON_AddStringToObject(payload, "event_id", eventId) ||
       !cJSON_AddNumberToObject(payload, "tick", (double)runtime->tick) ||
       !cJSON_AddStringToObject(payload, "name", name) ||
       !cJSON_AddBoolToObject(payload, "public", isPublic) ||
       !cJSON_AddItemToObject(payload, "data", data))
    {
        cJSON_Delete(data);
        cJSON_Delete(payload);
        return false;
    }
    return protocolSend("game_event", NULL, payload) == IPC_OK;
}

static bool validResults(const cJSON *results)
{
    if(!cJSON_IsArray(results))
    {
        return false;
    }
    for(const cJSON *item = results->child; item; item = item->next)
    {
        const char *id;
        int score;
        if(!cJSON_IsObject(item) || !jsonGetString(item, "player_id", &id) ||
           !jsonIsUuid(id) || !jsonGetInt(item, "score", &score))
        {
            return false;
        }
        for(const cJSON *previous = results->child; previous != item; previous = previous->next)
        {
            const char *previousId;
            if(!jsonGetString(previous, "player_id", &previousId) || !strcmp(id, previousId))
            {
                return false;
            }
        }
    }
    return true;
}

bool gameEmitOver(const SDK_RUNTIME *runtime, cJSON *results)
{
    cJSON *payload = cJSON_CreateObject();
    if(overSent || !runtime || !runtime->loop || runtime->tick > MAX_SEQ ||
       !validResults(results) || !payload ||
       !cJSON_AddNumberToObject(payload, "tick", (double)runtime->tick) ||
       !cJSON_AddItemToObject(payload, "results", results))
    {
        cJSON_Delete(results);
        cJSON_Delete(payload);
        return false;
    }
    if(protocolSend("game_over", NULL, payload) != IPC_OK)
    {
        return false;
    }
    overSent = true;
    return true;
}

void gameDestroy(void)
{
    gameOnDestroy();
    overSent = false;
}
