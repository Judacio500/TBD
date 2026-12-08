/*
 * 1. Initialize -> Set up IPC and an empty runtime.
 * 2. Receive    -> Read one bounded frame (blocking for now).
 * 3. Decode     -> Validate the protocol envelope.
 * 4. Dispatch   -> Hand over application logic to protocol.c.
 * 5. Release    -> Dispose of per-message and process-owned resources.
 *
 * PROVIDED: The synchronous outer loop is working. In the concurrency block,
 * a reader thread will queue frames and the simulation owner will dispatch.
 */
#include "protocol.h"
#include <stdio.h>
#include <stdlib.h>

int main(void)
{
    if (!ipcInit()) return 1;
    SDK_RUNTIME runtime = {0};
    char *frame = malloc(IPC_MAX_LINE + 1u);
    if (!frame) return 1;
    int exitCode = 0;
    fprintf(stderr, "[SDK] Foundation started (synchronous scaffold)\n");
    for (;;)
    {
        IPC_STATUS status = ipcReceive(frame);
        if (status == IPC_EOF) break;
        if (status != IPC_OK)
        {
            bool fatal = status == IPC_TRUNCATED || status == IPC_IO_ERROR;
            const char *code = status == IPC_TOO_LARGE ? "FRAME_TOO_LARGE" : "BAD_JSON";
            if (status == IPC_IO_ERROR || protocolError(NULL, code, "Invalid IPC frame", fatal) != IPC_OK || fatal)
            { exitCode = 1; break; }
            continue;
        }
        SDK_MESSAGE message;
        SDK_DECODE decoded = protocolDecode(frame, &message);
        SDK_FLOW flow = SDK_CONTINUE;
        if (decoded != SDK_DECODE_OK)
        {
            bool fatal = decoded == SDK_UNSUPPORTED_VERSION;
            const char *code = fatal ? "UNSUPPORTED_VERSION" :
                decoded == SDK_BAD_JSON ? "BAD_JSON" : "INVALID_PAYLOAD";
            if (protocolError(message.id, code, "Invalid protocol envelope", fatal) != IPC_OK || fatal)
                flow = SDK_STOP_ERROR;
        }
        else flow = protocolDispatch(&runtime, &message);
        protocolRelease(&message);
        if (flow != SDK_CONTINUE)
        {
            exitCode = flow == SDK_STOP_ERROR ? 1 : 0;
            break;
        }
    }
    runtimeDestroy(&runtime);
    free(frame);
    return exitCode;
}
