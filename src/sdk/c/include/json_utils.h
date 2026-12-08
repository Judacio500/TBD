#ifndef SDK_JSON_UTILS_H
#define SDK_JSON_UTILS_H
#include <stdbool.h>
#include <stdint.h>
#include <cJSON.h>
/* Caller owns returned tree; free with cJSON_Delete. */
cJSON *jsonParseObject(const char *text);
bool jsonGetInt(const cJSON *object, const char *key, int *out);
bool jsonGetU32(const cJSON *object, const char *key, uint32_t *out);
bool jsonGetSeq(const cJSON *object, const char *key, uint64_t *out);
bool jsonGetString(const cJSON *object, const char *key, const char **out);
const cJSON *jsonGetObject(const cJSON *object, const char *key);
bool jsonIsUuid(const char *text);
/* Exact JSON substring, including original numeric spelling; free() by caller.
 * Use only on a frame already accepted by jsonParseObject. */
char *jsonCopyRawObject(const char *objectText, const char *key);
#endif
