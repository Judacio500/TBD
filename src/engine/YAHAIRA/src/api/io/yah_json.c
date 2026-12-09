#include "yah_json.h"
#include "../core/yah_hash.h"
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#include <math.h>
#include <limits.h>
#include <errno.h>
#include <ctype.h>

#define YAH_JSON_MAX_DEPTH 128

typedef struct
{
    const char *cursor;
    int depth;
} YAH_JSON_PARSER;

static void skipWhitespace(YAH_JSON_PARSER *parser)
{
    while (*parser->cursor == ' ' || *parser->cursor == '\n' || *parser->cursor == '\r' || *parser->cursor == '\t')
    {
        parser->cursor++;
    }
}
static int take(YAH_JSON_PARSER *parser, char token)
{
    skipWhitespace(parser);
    if (*parser->cursor != token)
    {
        return 0;
    }
    parser->cursor++;
    return 1;
}
static void hashByte(uint32_t *hash, unsigned char byte)
{
    *hash = (*hash ^ byte) * 16777619u;
}
static int readHex(YAH_JSON_PARSER *parser, unsigned int *value)
{
    *value = 0;
    for (int i = 0; i < 4; i++)
    {
        unsigned char c = (unsigned char)*parser->cursor;
        unsigned int digit;
        if (c >= '0' && c <= '9')
        {
            digit = c - '0';
        }
        else if (c >= 'a' && c <= 'f')
        {
            digit = c - 'a' + 10;
        }
        else if (c >= 'A' && c <= 'F')
        {
            digit = c - 'A' + 10;
        }
        else
        {
            return 0;
        }
        parser->cursor++;
        *value = (*value << 4) | digit;
    }
    return 1;
}
static void hashCodepoint(uint32_t *hash, unsigned int code)
{
    if (code <= 0x7f)
    {
        hashByte(hash, (unsigned char)code);
    }
    else if (code <= 0x7ff)
    {
        hashByte(hash, (unsigned char)(0xc0 | (code >> 6)));
        hashByte(hash, (unsigned char)(0x80 | (code & 63)));
    }
    else if (code <= 0xffff)
    {
        hashByte(hash, (unsigned char)(0xe0 | (code >> 12)));
        hashByte(hash, (unsigned char)(0x80 | ((code >> 6) & 63)));
        hashByte(hash, (unsigned char)(0x80 | (code & 63)));
    }
    else
    {
        hashByte(hash, (unsigned char)(0xf0 | (code >> 18)));
        hashByte(hash, (unsigned char)(0x80 | ((code >> 12) & 63)));
        hashByte(hash, (unsigned char)(0x80 | ((code >> 6) & 63)));
        hashByte(hash, (unsigned char)(0x80 | (code & 63)));
    }
}
static int parseString(YAH_JSON_PARSER *parser, uint32_t *hash)
{
    if (!take(parser, '"'))
    {
        return 0;
    }
    *hash = 2166136261u;
    while (*parser->cursor && *parser->cursor != '"')
    {
        unsigned char c = (unsigned char)*parser->cursor++;
        if (c < 32)
        {
            return 0;
        }
        if (c == '\\')
        {
            c = (unsigned char)*parser->cursor;
            if (!c)
            {
                return 0;
            }
            parser->cursor++;
            switch (c)
            {
                case '"': case '\\': case '/': break;
                case 'b': c = '\b'; break;
                case 'f': c = '\f'; break;
                case 'n': c = '\n'; break;
                case 'r': c = '\r'; break;
                case 't': c = '\t'; break;
                case 'u':
                {
                    unsigned int code;
                    if (!readHex(parser, &code))
                    {
                        return 0;
                    }
                    if (code >= 0xd800 && code <= 0xdbff)
                    {
                        unsigned int low;
                        if (parser->cursor[0] != '\\' || parser->cursor[1] != 'u')
                        {
                            return 0;
                        }
                        parser->cursor += 2;
                        if (!readHex(parser, &low) || low < 0xdc00 || low > 0xdfff)
                        {
                            return 0;
                        }
                        code = 0x10000 + ((code - 0xd800) << 10) + low - 0xdc00;
                    }
                    else if (code >= 0xdc00 && code <= 0xdfff)
                    {
                        return 0;
                    }
                    hashCodepoint(hash, code);
                    continue;
                }
                default: return 0;
            }
        }
        hashByte(hash, c);
    }
    if (*parser->cursor != '"')
    {
        return 0;
    }
    parser->cursor++;
    return 1;
}
static int parseNumber(YAH_JSON_PARSER *parser, YAH_VALUE *value)
{
    const char *start = parser->cursor;
    const char *p = start;
    if (*p == '-')
    {
        p++;
    }
    if (*p == '0')
    {
        p++;
    }
    else
    {
        if (*p < '1' || *p > '9')
        {
            return 0;
        }
        while (isdigit((unsigned char)*p))
        {
            p++;
        }
    }
    if (*p == '.')
    {
        p++;
        if (!isdigit((unsigned char)*p))
        {
            return 0;
        }
        while (isdigit((unsigned char)*p))
        {
            p++;
        }
    }
    if (*p == 'e' || *p == 'E')
    {
        p++;
        if (*p == '+' || *p == '-')
        {
            p++;
        }
        if (!isdigit((unsigned char)*p))
        {
            return 0;
        }
        while (isdigit((unsigned char)*p))
        {
            p++;
        }
    }
    char *end;
    int integer = 1;
    for (const char *c = start; c < p; c++)
    {
        if (*c == '.' || *c == 'e' || *c == 'E')
        {
            integer = 0;
        }
    }
    errno = 0;
    if (integer)
    {
        long long n = strtoll(start, &end, 10);
        if (end != p || errno == ERANGE || n < INT_MIN || n > INT_MAX)
        {
            return 0;
        }
        *value = yahValueFromInt((int)n);
        parser->cursor = p;
        return 1;
    }
    errno = 0;
    float number = strtof(start, &end);
    if (end != p || !isfinite(number) || errno == ERANGE)
    {
        return 0;
    }
    *value = yahValueFromFloat(number);
    parser->cursor = p;
    return 1;
}
static int parseValue(YAH_JSON_PARSER *parser, YAH_VALUE *value);
static void convertVec4(YAH_VALUE *value)
{
    if (value->type != YAH_TYPE_ARRAY || value->data.array.count != 4)
    {
        return;
    }
    float vec[4];
    for (int i = 0; i < 4; i++)
    {
        YAH_VALUE *item = &value->data.array.items[i];
        if (item->type != YAH_TYPE_INT && item->type != YAH_TYPE_FLOAT)
        {
            return;
        }
        vec[i] = item->type == YAH_TYPE_INT ? (float)item->data.i : item->data.f;
    }
    yahFreeValue(value);
    *value = yahValueFromVec4(vec);
}
static YAH_DICT *parseDict(YAH_JSON_PARSER *parser)
{
    YAH_DICT *dict = yahCreateDict(10);
    if (!dict || take(parser, '}'))
    {
        return dict;
    }
    do
    {
        uint32_t keyHash;
        YAH_VALUE value = {0};
        if (!parseString(parser, &keyHash) || !take(parser, ':') || !parseValue(parser, &value))
        {
            yahFreeValue(&value);
            break;
        }
        if (keyHash == yahHashString("color") || keyHash == yahHashString("rotation") || keyHash == yahHashString("position"))
        {
            convertVec4(&value);
        }
        if (keyHash == yahHashString("vertices") && value.type == YAH_TYPE_ARRAY)
        {
            for (int i = 0; i < value.data.array.count; i++)
            {
                convertVec4(&value.data.array.items[i]);
            }
        }
        if (yahDictSet(dict, keyHash, value))
        {
            yahFreeValue(&value);
            break;
        }
        if (take(parser, '}'))
        {
            return dict;
        }
    } while (take(parser, ','));
    yahFreeDict(dict);
    return NULL;
}
static int parseArray(YAH_JSON_PARSER *parser, YAH_VALUE *value)
{
    YAH_VALUE *items = NULL;
    int count = 0, capacity = 0;
    if (take(parser, ']'))
    {
        *value = yahValueFromArray(NULL, 0);
        return 1;
    }
    do
    {
        if (count == capacity)
        {
            if (capacity > INT_MAX / 2)
            {
                break;
            }
            int newCapacity = capacity ? capacity * 2 : 8;
            if ((size_t)newCapacity > SIZE_MAX / sizeof(*items))
            {
                break;
            }
            YAH_VALUE *newItems = realloc(items, (size_t)newCapacity * sizeof(*items));
            if (!newItems)
            {
                break;
            }
            items = newItems;
            capacity = newCapacity;
        }
        items[count] = (YAH_VALUE){0};
        if (!parseValue(parser, &items[count]))
        {
            yahFreeValue(&items[count]);
            break;
        }
        count++;
        if (take(parser, ']'))
        {
            *value = yahValueFromArray(items, count);
            return 1;
        }
    } while (take(parser, ','));
    YAH_VALUE partial = yahValueFromArray(items, count);
    yahFreeValue(&partial);
    return 0;
}
static int parseValue(YAH_JSON_PARSER *parser, YAH_VALUE *value)
{
    skipWhitespace(parser);
    if (parser->depth >= YAH_JSON_MAX_DEPTH)
    {
        return 0;
    }
    if (take(parser, '{'))
    {
        parser->depth++;
        YAH_DICT *dict = parseDict(parser);
        parser->depth--;
        if (!dict)
        {
            return 0;
        }
        *value = yahValueFromDict(dict);
        return 1;
    }
    if (take(parser, '['))
    {
        parser->depth++;
        int result = parseArray(parser, value);
        parser->depth--;
        return result;
    }
    if (*parser->cursor == '"')
    {
        uint32_t hash;
        if (!parseString(parser, &hash))
        {
            return 0;
        }
        *value = yahValueFromHash(hash);
        return 1;
    }
    if (strncmp(parser->cursor, "true", 4) == 0)
    {
        parser->cursor += 4;
        *value = yahValueFromInt(1);
        return 1;
    }
    if (strncmp(parser->cursor, "false", 5) == 0)
    {
        parser->cursor += 5;
        *value = yahValueFromInt(0);
        return 1;
    }
    if (strncmp(parser->cursor, "null", 4) == 0)
    {
        parser->cursor += 4;
        *value = (YAH_VALUE){0};
        return 1;
    }
    return parseNumber(parser, value);
}
YAH_DICT *yahParseJsonString(const char *jsonString)
{
    if (!jsonString)
    {
        return NULL;
    }
    if (strncmp(jsonString, "\xef\xbb\xbf", 3) == 0)
    {
        jsonString += 3;
    }
    YAH_JSON_PARSER parser = {jsonString, 0};
    if (!take(&parser, '{'))
    {
        return NULL;
    }
    YAH_DICT *dict = parseDict(&parser);
    skipWhitespace(&parser);
    if (*parser.cursor)
    {
        yahFreeDict(dict);
        return NULL;
    }
    return dict;
}
YAH_DICT *yahParseJson(const char *path)
{
    if (!path)
    {
        return NULL;
    }
    FILE *file = fopen(path, "rb");
    if (!file)
    {
        return NULL;
    }
    if (fseek(file, 0, SEEK_END))
    {
        fclose(file);
        return NULL;
    }
    long length = ftell(file);
    if (length < 0 || (uintmax_t)length >= SIZE_MAX || fseek(file, 0, SEEK_SET))
    {
        fclose(file);
        return NULL;
    }
    char *buffer = malloc((size_t)length + 1);
    if (!buffer)
    {
        fclose(file);
        return NULL;
    }
    size_t size = fread(buffer, 1, (size_t)length, file);
    fclose(file);
    buffer[size] = '\0';
    YAH_DICT *dict = size == (size_t)length && !memchr(buffer, 0, size) ? yahParseJsonString(buffer) : NULL;
    free(buffer);
    return dict;
}
