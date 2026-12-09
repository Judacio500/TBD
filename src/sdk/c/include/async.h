#ifndef SDK_ASYNC_H
#define SDK_ASYNC_H
#include "ipc.h"
#include <stdint.h>
/* Process-scoped workers. Only main owns the engine. */
bool asyncStart(void);
bool asyncReceive(IPC_STATUS *status, char **frame);
IPC_STATUS asyncSend(const char *text, bool replaceable);
bool asyncHealthy(void);
bool asyncDrain(void);
uint64_t sdkNowNs(void);
void sdkSleepMs(unsigned ms);
#endif
