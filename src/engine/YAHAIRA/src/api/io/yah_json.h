#ifndef YAH_JSON_H
#define YAH_JSON_H
#include "../core/yah_types.h"
/* Legacy entry point loads a file; yahParseJsonString parses in-memory UTF-8. */
YAH_DICT *yahParseJson(const char *path);
YAH_DICT *yahParseJsonString(const char *jsonString);
#endif
