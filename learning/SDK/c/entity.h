#ifndef ENTITY_H
#define ENTITY_H

/* El transporte admite líneas de hasta 4096 bytes de contenido. */
#define IPC_MAX_LINE 4096

typedef enum
{
    IPC_OK,
    IPC_EOF,
    IPC_INVALID,
    IPC_IO_ERROR
} IPC_STATUS;

/* Recibe una línea de Java, sin el delimitador. Bloquea si no hay datos.
 * buffer debe tener al menos IPC_MAX_LINE + 1 bytes. */
IPC_STATUS ipcReceive(char buffer[IPC_MAX_LINE + 1]);

/* Envía una línea a Java y fuerza su salida del buffer de stdout.
 * Devuelve IPC_INVALID si contiene CR/LF o excede el límite. */
IPC_STATUS ipcSend(const char *message);

#endif
