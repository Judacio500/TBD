#ifndef SDK_PROTOCOL_H
#define SDK_PROTOCOL_H
#include "runtime.h"
#include "ipc.h"

typedef enum
{
    SDK_CONTINUE, SDK_STOP_OK, SDK_STOP_ERROR
} SDK_FLOW;

typedef struct
{
    cJSON *root;             /* Owned by this message. */
    const cJSON *payload;    /* Borrowed from root. */
    const char *type;        /* Borrowed from root. */
    const char *id;          /* Borrowed, NULL for spontaneous events. */
    const char *frame;       /* Borrowed from main's receive buffer. */
} SDK_MESSAGE;

typedef enum
{
    SDK_DECODE_OK, SDK_BAD_JSON, SDK_INVALID_PAYLOAD, SDK_UNSUPPORTED_VERSION
} SDK_DECODE;

SDK_DECODE protocolDecode(const char *frame, SDK_MESSAGE *message);
void protocolRelease(SDK_MESSAGE *message);
/* Takes ownership of payload on every path, including failure. */
IPC_STATUS protocolSend(const char *type, const char *id, cJSON *payload);
IPC_STATUS protocolError(const char *id, const char *code, const char *text, bool fatal);
/* Extract exact scene bytes. Caller owns *scene; init borrows it. */
bool protocolReadInit(const SDK_MESSAGE *message, SDK_INIT *init, char **scene);
SDK_FLOW protocolDispatch(SDK_RUNTIME *runtime, const SDK_MESSAGE *message);
#endif
