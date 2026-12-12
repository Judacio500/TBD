#include "yah.h"
#include <stdio.h>
#include <stdlib.h>
#include <time.h>
#include <stdint.h>

static YAH_VALUE *linearGet(YAH_DICT *dict, uint32_t key)
{
    for (int i = 0; i < dict->count; i++)
    {
        if (dict->entries[i].key == key)
        {
            return &dict->entries[i].value;
        }
    }
    return NULL;
}
static int benchmark(int count, int queries)
{
    YAH_DICT *dict = yahCreateDict(count);
    if (!dict)
    {
        return -1;
    }
    for (int i = 0; i < count; i++)
    {
        if (yahDictSetInt(dict, (uint32_t)i * 2654435761u, i))
        {
            yahFreeDict(dict);
            return -1;
        }
    }
    uint32_t random = 1001;
    volatile uint64_t sum = 0;
    clock_t start = clock();
    for (int i = 0; i < queries; i++)
    {
        random = random * 1664525u + 1013904223u;
        YAH_VALUE *value = linearGet(dict, (random % (uint32_t)count) * 2654435761u);
        if (value)
        {
            sum += (uint32_t)value->data.i;
        }
    }
    double linear = (double)(clock() - start) / CLOCKS_PER_SEC;
    uint64_t expected = sum;
    sum = 0;
    random = 1001;
    start = clock();
    for (int i = 0; i < queries; i++)
    {
        random = random * 1664525u + 1013904223u;
        YAH_VALUE *value = yahDictGet(dict, (random % (uint32_t)count) * 2654435761u);
        if (value)
        {
            sum += (uint32_t)value->data.i;
        }
    }
    double indexed = (double)(clock() - start) / CLOCKS_PER_SEC;
    printf("%6d entries | linear %9.3f ns/get | yahDictGet %9.3f ns/get\n", count, linear * 1e9 / queries, indexed * 1e9 / queries);
    yahFreeDict(dict);
    return sum == expected ? 0 : -1;
}
int main(void)
{
    return benchmark(8, 200000) || benchmark(100, 200000) || benchmark(1000, 200000) || benchmark(10000, 200000) ? EXIT_FAILURE : EXIT_SUCCESS;
}
