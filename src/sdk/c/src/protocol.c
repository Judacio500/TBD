/*
 * 1. Decode   -> Parse and validate the envelope (PROVIDED).
 * 2. Dispatch -> Select a handler using the type.
 * 3. Execute  -> Validate the payload and update the runtime.
 * 4. Respond  -> Build the appropriate C01 response.
 * 5. Release  -> The caller frees the parsed envelope (PROVIDED).
 */
#include "protocol.h"
#include "serializer.h"
#include "async.h"
#include "game_adapter.h"
#include <stdlib.h>
#include <string.h>

static bool validId(const char *id)
{
    size_t n = strlen(id);
    if (n == 0 || n > 64) return false;
    for (size_t i = 0; i < n; ++i)
        if ((unsigned char)id[i] < 32 || (unsigned char)id[i] > 126) return false;
    return true;
}
static bool validType(const char *type)
{
    if (!type || !*type) return false;
    for (const char *p = type; *p; ++p)
        if (!(*p >= 'a' && *p <= 'z') && !(*p >= '0' && *p <= '9') && *p != '_') return false;
    return true;
}
SDK_DECODE protocolDecode(const char *frame, SDK_MESSAGE *message)
{
    *message = (SDK_MESSAGE){0};
    message->frame = frame;
    message->root = jsonParseObject(frame);
    if (!message->root) return SDK_BAD_JSON;
    const cJSON *id = cJSON_GetObjectItemCaseSensitive(message->root, "id");
    if (id)
    {
        if (!cJSON_IsString(id) || !validId(id->valuestring)) return SDK_INVALID_PAYLOAD;
        message->id = id->valuestring;
    }
    int version;
    if (!jsonGetInt(message->root, "version", &version)) return SDK_INVALID_PAYLOAD;
    if (version != 1) return SDK_UNSUPPORTED_VERSION;
    if (!jsonGetString(message->root, "type", &message->type) || !validType(message->type))
        return SDK_INVALID_PAYLOAD;
    message->payload = jsonGetObject(message->root, "payload");
    if (!message->payload) return SDK_INVALID_PAYLOAD;
    const char *t = message->type;
    if ((!strcmp(t, "init") || !strcmp(t, "shutdown") || !strcmp(t, "player_join") ||
        !strcmp(t, "player_leave")) && !message->id) return SDK_INVALID_PAYLOAD;
    if (!strcmp(t, "input") && message->id) return SDK_INVALID_PAYLOAD;
    return SDK_DECODE_OK;
}
void protocolRelease(SDK_MESSAGE *message)
{
    cJSON_Delete(message->root);
    *message = (SDK_MESSAGE){0};
}
IPC_STATUS protocolSend(const char *type, const char *id, cJSON *payload)
{
    cJSON *root = cJSON_CreateObject();
    IPC_STATUS result = IPC_IO_ERROR;
    if (!root || !validType(type) || !cJSON_IsObject(payload) ||
        (id && !validId(id))) goto cleanup;
    if (!cJSON_AddNumberToObject(root, "version", 1) ||
        !cJSON_AddStringToObject(root, "type", type) ||
        (id && !cJSON_AddStringToObject(root, "id", id))) goto cleanup;
    if (!cJSON_AddItemToObject(root, "payload", payload)) goto cleanup;
    payload = NULL; /* Ownership transferred to root. */
    char *text = cJSON_PrintUnformatted(root);
    if (text)
    {
        result = asyncSend(text, strcmp(type, "snapshot") == 0);
        cJSON_free(text);
    }
cleanup:
    cJSON_Delete(payload);
    cJSON_Delete(root);
    return result;
}
IPC_STATUS protocolError(const char *id, const char *code, const char *text, bool fatal)
{
    cJSON *payload = cJSON_CreateObject();
    if (!payload || !cJSON_AddStringToObject(payload, "code", code) ||
        !cJSON_AddStringToObject(payload, "message", text) ||
        !cJSON_AddBoolToObject(payload, "fatal", fatal))
    {
        cJSON_Delete(payload);
        return IPC_IO_ERROR;
    }
    return protocolSend("error", id, payload);
}

/* PROVIDED: Extract common initialization fields without rewriting the scene.
 * Full game/version semantics and scene-key/hash validation belong to integration.
 */
bool protocolReadInit(const SDK_MESSAGE *message, SDK_INIT *init, char **scene)
{
    *init = (SDK_INIT){0};
    *scene = NULL;
    const cJSON *p = message->payload;
    const char *gameId, *worldId, *gameVersion;
    if (!jsonGetString(p, "room_id", &init->roomId) || !jsonIsUuid(init->roomId) ||
        !jsonGetString(p, "game_id", &gameId) || !jsonIsUuid(gameId) ||
        !jsonGetString(p, "world_id", &worldId) || !jsonIsUuid(worldId) ||
        !jsonGetString(p, "game_version", &gameVersion) || !*gameVersion ||
        !jsonGetInt(p, "tick_rate", &init->tickRate) || init->tickRate < 1 || init->tickRate > 120 ||
        !jsonGetInt(p, "snapshot_rate", &init->snapshotRate) || init->snapshotRate < 1 ||
        init->snapshotRate > 60 || init->snapshotRate > init->tickRate || !jsonGetObject(p, "scene")) return false;
    char *rawPayload = jsonCopyRawObject(message->frame, "payload");
    if (!rawPayload) return false;
    *scene = jsonCopyRawObject(rawPayload, "scene");
    free(rawPayload);
    init->scene = *scene;
    return *scene != NULL;
}

SDK_FLOW protocolDispatch(SDK_RUNTIME *runtime, const SDK_MESSAGE *message)
{
    if(strcmp(message->type, "init") == 0)
    {
        if(runtime->loop)
        {
            return protocolError(message->id, "INVALID_PAYLOAD", "Runtime already initialized", false)
                == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
        }
        SDK_INIT init;
        char *scene = NULL;
        if(!protocolReadInit(message, &init, &scene))
        {
            free(scene);
            return protocolError(message->id, "INVALID_PAYLOAD", "Invalid initialization parameters", false)
                == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
        }
        bool started = runtimeStart(runtime, &init);
        free(scene);
        if(!started)
        {
            protocolError(message->id, "ENGINE_FAILED", "Could not initialize the simulation", true);
            return SDK_STOP_ERROR;
        }
        if(!gameOnStart(runtime, message->payload))
        {
            protocolError(message->id, "ENGINE_FAILED", "Game initialization failed", true);
            return SDK_STOP_ERROR;
        }
        cJSON *snapshot = serializerSnapshot(runtime);
        cJSON *payload = cJSON_CreateObject();
        if(!snapshot || !payload || !cJSON_AddItemToObject(payload, "snapshot", snapshot))
        {
            cJSON_Delete(snapshot);
            cJSON_Delete(payload);
            protocolError(message->id, "ENGINE_FAILED", "Could not serialize initial snapshot", true);
            return SDK_STOP_ERROR;
        }
        return protocolSend("ready", message->id, payload) == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
    }
    else if(strcmp(message->type, "shutdown") == 0)
    {
        if(message->payload->child != NULL)
        {
            return protocolError(message->id, "INVALID_PAYLOAD", "Shutdown payload must be empty", false)
                == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
        }
        return protocolSend("bye", message->id, cJSON_CreateObject()) == IPC_OK ? SDK_STOP_OK : SDK_STOP_ERROR;
    }
    else if(strcmp(message->type, "player_join") == 0)
    {
        return gameJoin(runtime, message);
    }
    else if(strcmp(message->type, "player_leave") == 0)
    {
        return gameLeave(runtime, message);
    }
    else if(strcmp(message->type, "input") == 0)
    {
        return gameInput(runtime, message);
    }
    return protocolError(message->id, "UNKNOWN_TYPE", "Unsupported operation", false)
        == IPC_OK ? SDK_CONTINUE : SDK_STOP_ERROR;
}
