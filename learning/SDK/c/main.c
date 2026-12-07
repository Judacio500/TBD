#include "ipc.h"
#include <stdio.h>

/* TODO: tu protocolo C. Recibe un frame completo (sin LF).
 * Valida e interpreta el contenido, conserva estado y decide si responder.
 * Puedes usar ipcSend cero, una o varias veces.
 * No imprimas datos de diagnostico en stdout.
 * Retorna IPC_OK para continuar, IPC_IO_ERROR si falla el transporte.
 * El eco es provisional y solo permite comprobar el canal. */
static IPC_STATUS handleMessage(const char *message)
{
    return ipcSend(message); /* TODO: reemplazar por tu logica. */
}

int main(void)
{
    char message[IPC_MAX_LINE + 1];
    fprintf(stderr, "[C] Proceso iniciado\n");

    for (;;)
    {
        IPC_STATUS status = ipcReceive(message);
        if (status == IPC_EOF) break;
        if (status == IPC_IO_ERROR) return 1;
        if (status == IPC_INVALID)
        {
            fprintf(stderr, "[C] Frame invalido; descartado\n");
            continue;
        }
        status = handleMessage(message);
        if (status != IPC_OK)
        {
            fprintf(stderr, "[C] Error al procesar o transmitir\n");
            return 1;
        }
    }
    fprintf(stderr, "[C] EOF: cierre ordenado\n");
    return 0;
}
