#ifndef SDK_GAME_ADAPTER_H
#define SDK_GAME_ADAPTER_H
#include "protocol.h"
/* Demonstration game policy; replace with actual game rules, not IPC code. */
SDK_FLOW gameJoin(SDK_RUNTIME *runtime, const SDK_MESSAGE *message);
SDK_FLOW gameLeave(SDK_RUNTIME *runtime, const SDK_MESSAGE *message);
SDK_FLOW gameInput(SDK_RUNTIME *runtime, const SDK_MESSAGE *message);
bool gameStep(SDK_RUNTIME *runtime);
void gameDestroy(void);
#endif
