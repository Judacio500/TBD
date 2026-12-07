#include "ipc.h"
#include <stdio.h>
#include <string.h>

IPC_STATUS ipcReceive(char buffer[IPC_MAX_LINE + 1])
{
    size_t length = 0;
    int invalid = 0;
    int pendingCR = 0;
    int ch;

    /* Un pipe es un flujo de bytes: una línea puede llegar en varios trozos.
     * getchar usa el buffer de stdio; no implica una syscall por byte. */
    while ((ch = getchar()) != EOF)
    {
        if (ch == '\n')
        {
            /* Aceptamos LF y CRLF, pero no CR dentro del mensaje. */
            buffer[length] = '\0';
            return invalid ? IPC_INVALID : IPC_OK;
        }
        if (pendingCR)
        {
            invalid = 1;
        }
        if (ch == '\r')
        {
            pendingCR = 1;
            continue;
        }
        if (ch == '\0' || length == IPC_MAX_LINE)
        {
            invalid = 1;
            continue; /* Consumir hasta LF para recuperar el siguiente frame. */
        }
        buffer[length++] = (char)ch;
    }

    buffer[length] = '\0';
    if (ferror(stdin)) return IPC_IO_ERROR;
    /* EOF a mitad de una línea no constituye un mensaje completo. */
    if (length || invalid || pendingCR) return IPC_INVALID;
    return IPC_EOF;
}

IPC_STATUS ipcSend(const char *message)
{
    if (!message || strlen(message) > IPC_MAX_LINE ||
        strchr(message, '\r') || strchr(message, '\n'))
    {
        return IPC_INVALID;
    }
    /* Nunca usar el texto recibido como format string. */
    if (fputs(message, stdout) == EOF || fputc('\n', stdout) == EOF ||
        fflush(stdout) == EOF)
    {
        return IPC_IO_ERROR;
    }
    return IPC_OK;
}
