#ifndef YAH_HASH_H
#define YAH_HASH_H
#include <stdint.h>
uint32_t yahHashString(const char *str);
uint32_t yahHashStringLength(const char *str, int length);
#endif
