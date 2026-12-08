#ifndef SDK_IPC_H
#define SDK_IPC_H
#include <stdbool.h>
#include <stddef.h>
#define IPC_MAX_LINE (1024u * 1024u)
/* Frame size excludes LF and optional CR. Caller owns a buffer of MAX+1 bytes. */
typedef enum
{
    IPC_OK, IPC_EOF, IPC_INVALID, IPC_TOO_LARGE, IPC_TRUNCATED, IPC_IO_ERROR
} IPC_STATUS;
bool ipcInit(void);
IPC_STATUS ipcReceive(char buffer[IPC_MAX_LINE + 1]);
IPC_STATUS ipcSend(const char *message);
bool ipcValidUtf8(const char *text);
#endif
