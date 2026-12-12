#ifndef SDK_VIEW_ADAPTER_H
#define SDK_VIEW_ADAPTER_H
#include <stdbool.h>
#include <stdint.h>
#include <cJSON.h>
#include "api/core/yah_types.h"

/* One view per process; call every function on the graphical owner thread.
 * Borrowed world is valid until the next viewPoll/viewClose; never mutate it.
 * Use yahCloneDict if a longer-lived or mutable copy is required. */
typedef struct
{
    char gameId[37], playerId[37], roomId[37];
    char *gameVersion;
    uint64_t seq, tick;
    YAH_DICT *world;
    char requestId[65];
    bool ready, stopping, failed;
} VIEW;
typedef void (*VIEW_EVENT)(const char *type, const cJSON *payload, void *user);
bool viewOpen(VIEW *view); /* Blocks until init_view, before creating the window. */
bool viewReady(VIEW *view); /* After window creation; launches IPC workers. */
bool viewPoll(VIEW *view, VIEW_EVENT event, void *user); /* Nonblocking, bounded batch. */
bool viewInput(VIEW *view, bool reliable, const cJSON *controls);
/* Call after graphical cleanup; sends bye or view_exit and drains output.
 * Then terminate using _Exit(success ? 0 : 1), because the process-scoped reader
 * may still be blocked on stdin. Do not return from main with live IPC workers. */
bool viewClose(VIEW *view);
const YAH_DICT *viewWorld(const VIEW *view);
#endif
