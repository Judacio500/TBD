/* PROVIDED: 1. Read bytes. 2. Delimit frames. 3. Validate. 4. Write and flush.
 * Application messages never include the LF delimiter. Only stdout is protocol.
 * One reader and one serialized writer; concurrency is added in the next block.
 */
#include "ipc.h"
#include <stdio.h>
#include <string.h>
#include <signal.h>
#ifdef _WIN32
#include <fcntl.h>
#include <io.h>
#endif

bool ipcInit(void)
{
#ifdef _WIN32
    /* Disable CRLF translation and Ctrl-Z-as-EOF on Windows pipes. */
    return _setmode(_fileno(stdin), _O_BINARY) != -1 &&
           _setmode(_fileno(stdout), _O_BINARY) != -1;
#else
    return signal(SIGPIPE, SIG_IGN) != SIG_ERR;
#endif
}

bool ipcValidUtf8(const char *text)
{
    const unsigned char *p = (const unsigned char *)text;
    if (!p) return false;
    while (*p)
    {
        unsigned char c = *p++;
        if (c < 0x80) continue;
        unsigned count;
        unsigned char low = 0x80, high = 0xbf;
        if (c >= 0xc2 && c <= 0xdf) count = 1;
        else if (c >= 0xe0 && c <= 0xef)
        {
            count = 2;
            if (c == 0xe0) low = 0xa0;
            if (c == 0xed) high = 0x9f;
        }
        else if (c >= 0xf0 && c <= 0xf4)
        {
            count = 3;
            if (c == 0xf0) low = 0x90;
            if (c == 0xf4) high = 0x8f;
        }
        else return false;
        for (unsigned i = 0; i < count; ++i)
        {
            if (*p < low || *p > high) return false;
            ++p;
            low = 0x80; high = 0xbf;
        }
    }
    return true;
}

IPC_STATUS ipcReceive(char buffer[IPC_MAX_LINE + 1])
{
    size_t n = 0;
    bool invalid = false, large = false, seen = false, cr = false;
    int ch;
    while ((ch = fgetc(stdin)) != EOF)
    {
        if (ch == '\n')
        {
            buffer[n] = '\0';
            if (large) return IPC_TOO_LARGE;
            if (invalid || !ipcValidUtf8(buffer)) return IPC_INVALID;
            return IPC_OK;
        }
        seen = true;
        if (cr) invalid = true; /* CR is legal only immediately before LF. */
        cr = ch == '\r';
        if (cr) continue;
        if (ch == 0) invalid = true;
        if (n < IPC_MAX_LINE) buffer[n++] = (char)ch;
        else large = true; /* Drain the rest of this frame before returning. */
    }
    buffer[0] = '\0';
    if (ferror(stdin)) return IPC_IO_ERROR;
    return seen ? IPC_TRUNCATED : IPC_EOF;
}

IPC_STATUS ipcSend(const char *message)
{
    if (!message || strchr(message, '\r') || strchr(message, '\n') ||
        !ipcValidUtf8(message)) return IPC_INVALID;
    size_t n = strlen(message);
    if (n > IPC_MAX_LINE) return IPC_TOO_LARGE;
    if (fwrite(message, 1, n, stdout) != n || fputc('\n', stdout) == EOF ||
        fflush(stdout) == EOF) return IPC_IO_ERROR;
    return IPC_OK;
}
