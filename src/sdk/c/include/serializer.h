#ifndef SDK_SERIALIZER_H
#define SDK_SERIALIZER_H
#include "runtime.h"

/* Owner thread only. Returns an owned typed snapshot or NULL on failure.
 * Does not advance tick or seq. Caller frees it or transfers ownership. */
cJSON *serializerSnapshot(const SDK_RUNTIME *runtime);
/* Returns an owned typed dictionary node, without taking ownership of world. */
cJSON *serializerWorld(const YAH_DICT *world);
#endif
