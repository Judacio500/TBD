/* PROVIDED: cJSON handles the protocol tree. The lexical walk below checks
 * strict JSON syntax and preserves original scene bytes, not game semantics.
 * In particular, cJSON_PrintUnformatted would erase the distinction 0 vs 0.0.
 */
#include "json_utils.h"
#include "ipc.h"
#include <limits.h>
#include <math.h>
#include <stdlib.h>
#include <string.h>
#define JSON_MAX_DEPTH 256u

static const char *skipSpace(const char *p)
{
    while (*p == ' ' || *p == '\t' || *p == '\r' || *p == '\n') ++p;
    return p;
}
static bool digit(char c) { return c >= '0' && c <= '9'; }
static bool hex(char c)
{
    return digit(c) || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
}
static const char *skipString(const char *p)
{
    if (*p++ != '"') return NULL;
    while (*p && *p != '"')
    {
        if ((unsigned char)*p < 32) return NULL;
        if (*p++ != '\\') continue;
        if (!*p) return NULL;
        if (*p == 'u')
        {
            ++p;
            bool nonzero = false;
            for (unsigned i = 0; i < 4; ++i)
            {
                if (!hex(*p)) return NULL;
                if (*p++ != '0') nonzero = true;
            }
            if (!nonzero) return NULL; /* cJSON strings cannot represent NUL. */
        }
        else if (strchr("\"\\/bfnrt", *p)) ++p;
        else return NULL;
    }
    return *p == '"' ? p + 1 : NULL;
}
static const char *skipNumber(const char *p)
{
    if (*p == '-') ++p;
    if (*p == '0') ++p;
    else
    {
        if (*p < '1' || *p > '9') return NULL;
        do { ++p; } while (digit(*p));
    }
    if (*p == '.')
    {
        ++p;
        if (!digit(*p)) return NULL;
        do { ++p; } while (digit(*p));
    }
    if (*p == 'e' || *p == 'E')
    {
        ++p;
        if (*p == '+' || *p == '-') ++p;
        if (!digit(*p)) return NULL;
        do { ++p; } while (digit(*p));
    }
    return p;
}
static const char *skipValue(const char *p, unsigned depth)
{
    if (depth > JSON_MAX_DEPTH) return NULL;
    p = skipSpace(p);
    if (*p == '"') return skipString(p);
    if (*p == '-' || digit(*p)) return skipNumber(p);
    if (strncmp(p, "true", 4) == 0) return p + 4;
    if (strncmp(p, "false", 5) == 0) return p + 5;
    if (strncmp(p, "null", 4) == 0) return p + 4;
    if (*p != '{' && *p != '[') return NULL;
    bool object = *p == '{';
    char close = object ? '}' : ']';
    p = skipSpace(p + 1);
    if (*p == close) return p + 1;
    for (;;)
    {
        if (object)
        {
            p = skipString(p);
            if (!p) return NULL;
            p = skipSpace(p);
            if (*p++ != ':') return NULL;
        }
        p = skipValue(p, depth + 1);
        if (!p) return NULL;
        p = skipSpace(p);
        if (*p == close) return p + 1;
        if (*p++ != ',') return NULL;
        p = skipSpace(p);
    }
}
static bool validateTree(const cJSON *node)
{
    if (cJSON_IsNumber(node) && !isfinite(node->valuedouble)) return false;
    for (const cJSON *a = node->child; a; a = a->next)
    {
        if (cJSON_IsObject(node))
            for (const cJSON *b = a->next; b; b = b->next)
                if (strcmp(a->string, b->string) == 0) return false;
        if (!validateTree(a)) return false;
    }
    return true;
}
cJSON *jsonParseObject(const char *text)
{
    if (!text || strlen(text) > IPC_MAX_LINE || !ipcValidUtf8(text)) return NULL;
    const char *end = skipValue(text, 0);
    if (!end || *skipSpace(end)) return NULL;
    cJSON *root = cJSON_ParseWithOpts(text, NULL, 1);
    if (!cJSON_IsObject(root) || !validateTree(root))
    {
        cJSON_Delete(root);
        return NULL;
    }
    return root;
}
static bool integer(const cJSON *object, const char *key, double min, double max, double *out)
{
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(object, key);
    if (!cJSON_IsNumber(item)) return false;
    double n = item->valuedouble;
    if (!isfinite(n) || n < min || n > max || trunc(n) != n) return false;
    *out = n;
    return true;
}
bool jsonGetInt(const cJSON *object, const char *key, int *out)
{
    double n;
    if (!out || !integer(object, key, INT32_MIN, INT32_MAX, &n)) return false;
    *out = (int)n;
    return true;
}
bool jsonGetU32(const cJSON *object, const char *key, uint32_t *out)
{
    double n;
    if (!out || !integer(object, key, 0, UINT32_MAX, &n)) return false;
    *out = (uint32_t)n;
    return true;
}
bool jsonGetSeq(const cJSON *object, const char *key, uint64_t *out)
{
    double n;
    if (!out || !integer(object, key, 0, 9007199254740991.0, &n)) return false;
    *out = (uint64_t)n;
    return true;
}
bool jsonGetString(const cJSON *object, const char *key, const char **out)
{
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(object, key);
    if (!out || !cJSON_IsString(item)) return false;
    *out = item->valuestring; /* Borrowed until root is deleted. */
    return true;
}
const cJSON *jsonGetObject(const cJSON *object, const char *key)
{
    const cJSON *item = cJSON_GetObjectItemCaseSensitive(object, key);
    return cJSON_IsObject(item) ? item : NULL;
}
bool jsonIsUuid(const char *text)
{
    if (!text || strlen(text) != 36) return false;
    for (unsigned i = 0; i < 36; ++i)
    {
        char c = text[i];
        if (i == 8 || i == 13 || i == 18 || i == 23)
        { if (c != '-') return false; }
        else if (!digit(c) && !(c >= 'a' && c <= 'f')) return false;
    }
    return true;
}
char *jsonCopyRawObject(const char *objectText, const char *key)
{
    if (!objectText || !key) return NULL;
    const char *p = skipSpace(objectText);
    if (*p++ != '{') return NULL;
    p = skipSpace(p);
    while (*p && *p != '}')
    {
        const char *nameEnd = skipString(p);
        if (!nameEnd) return NULL;
        cJSON *name = cJSON_ParseWithLength(p, (size_t)(nameEnd - p));
        if (!cJSON_IsString(name)) { cJSON_Delete(name); return NULL; }
        bool match = strcmp(name->valuestring, key) == 0;
        cJSON_Delete(name);
        p = skipSpace(nameEnd);
        if (*p++ != ':') return NULL;
        p = skipSpace(p);
        const char *end = skipValue(p, 0);
        if (!end) return NULL;
        if (match)
        {
            if (*p != '{') return NULL;
            size_t n = (size_t)(end - p);
            char *copy = malloc(n + 1);
            if (!copy) return NULL;
            memcpy(copy, p, n);
            copy[n] = '\0';
            return copy;
        }
        p = skipSpace(end);
        if (*p != ',') return NULL;
        p = skipSpace(p + 1);
    }
    return NULL;
}
