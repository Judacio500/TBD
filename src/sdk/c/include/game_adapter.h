#ifndef SDK_GAME_ADAPTER_H
#define SDK_GAME_ADAPTER_H
#include "protocol.h"

/* Game implementation: link exactly one source file implementing these hooks.
 * All hooks run on the simulation owner thread. Borrowed arguments must not
 * escape the call. Reject must leave the game and engine queue unchanged.
 * Fatal aborts the room. Join/leave queue changes; the SDK steps and replies.
 */
typedef enum
{
    GAME_ACCEPT, GAME_REJECT, GAME_FATAL
} GAME_RESULT;

typedef enum
{
    GAME_INPUT_STATE, GAME_INPUT_EVENT
} GAME_INPUT_MODE;

bool gameOnStart(SDK_RUNTIME *runtime, const cJSON *initPayload);
GAME_RESULT gameOnJoin(SDK_RUNTIME *runtime, const char *playerId);
GAME_RESULT gameOnLeave(SDK_RUNTIME *runtime, const char *playerId);
GAME_RESULT gameOnInput(SDK_RUNTIME *runtime, const char *playerId,
                        uint64_t inputSeq, GAME_INPUT_MODE mode, const cJSON *controls);
bool gameBeforeStep(SDK_RUNTIME *runtime);
bool gameAfterStep(SDK_RUNTIME *runtime);
/* Edit only the SDK-owned deep copy; never free it or retain its address. */
bool gameProjectWorld(const SDK_RUNTIME *runtime, YAH_DICT *copy);
void gameOnDestroy(void);

/* Reliable event API. Owner thread only, normally from gameAfterStep().
 * Takes ownership of data/results on every path. False must be propagated
 * as a fatal failure. game_over can be sent only once per process/room.
 */
bool gameEmitEvent(const SDK_RUNTIME *runtime, const char *eventId,
                   const char *name, cJSON *data, bool isPublic);
bool gameEmitOver(const SDK_RUNTIME *runtime, cJSON *results);

/* SDK internals: not implemented or called by the game. */
SDK_FLOW gameJoin(SDK_RUNTIME *runtime, const SDK_MESSAGE *message);
SDK_FLOW gameLeave(SDK_RUNTIME *runtime, const SDK_MESSAGE *message);
SDK_FLOW gameInput(SDK_RUNTIME *runtime, const SDK_MESSAGE *message);
bool gameStep(SDK_RUNTIME *runtime);
void gameDestroy(void);
#endif
