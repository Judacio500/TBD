/* 1. Read -> Reader blocks only on stdin or a full inbound queue.
 * 2. Transfer -> Owner takes complete frames; never share engine pointers.
 * 3. Publish -> Reliable FIFO plus a single replaceable snapshot.
 * 4. Write -> Writer alone touches stdout; owner watches output progress.
 * 5. Exit -> Process-scoped workers may remain blocked on stdin at shutdown.
 */
#ifndef _WIN32
#define _POSIX_C_SOURCE 200809L
#endif
#include "async.h"
#include <pthread.h>
#include <stdlib.h>
#include <string.h>
#include <time.h>
#ifdef _WIN32
#include <windows.h>
#endif
#define CAPACITY 1024u
#define BYTE_LIMIT (16u * 1024u * 1024u)
#define STALL_NS UINT64_C(5000000000)
typedef struct
{
    IPC_STATUS status;
    char *text;
    size_t bytes;
} FRAME;
typedef struct
{
    FRAME items[CAPACITY];
    unsigned head, count;
    size_t bytes;
} QUEUE;
static QUEUE incoming, outgoing;
static FRAME latest;
static pthread_mutex_t lock = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t changed = PTHREAD_COND_INITIALIZER;
static bool failed, writing, started;
static uint64_t lastProgress;
uint64_t sdkNowNs(void)
{
#ifdef _WIN32
    LARGE_INTEGER t, f;
    QueryPerformanceCounter(&t);
    QueryPerformanceFrequency(&f);
    return (uint64_t)(t.QuadPart / f.QuadPart) * UINT64_C(1000000000) +
        (uint64_t)((t.QuadPart % f.QuadPart) * 1000000000.0 / f.QuadPart);
#else
    struct timespec t;
    clock_gettime(CLOCK_MONOTONIC, &t);
    return (uint64_t)t.tv_sec * UINT64_C(1000000000) + (uint64_t)t.tv_nsec;
#endif
}
void sdkSleepMs(unsigned ms)
{
#ifdef _WIN32
    Sleep(ms);
#else
    struct timespec t = {(time_t)(ms / 1000), (long)(ms % 1000) * 1000000L};
    nanosleep(&t, NULL);
#endif
}
static bool full(const QUEUE *q, size_t bytes)
{
    return q->count == CAPACITY || q->bytes + bytes > BYTE_LIMIT;
}
static void push(QUEUE *q, FRAME f)
{
    q->items[(q->head + q->count) % CAPACITY] = f;
    q->count++;
    q->bytes += f.bytes;
}
static FRAME pop(QUEUE *q)
{
    FRAME f = q->items[q->head];
    q->head = (q->head + 1) % CAPACITY;
    q->count--;
    q->bytes -= f.bytes;
    return f;
}
static void fail(void)
{
    pthread_mutex_lock(&lock);
    failed = true;
    pthread_cond_broadcast(&changed);
    pthread_mutex_unlock(&lock);
}
static void *reader(void *unused)
{
    (void)unused;
    char *buffer = malloc(IPC_MAX_LINE + 1u);
    if(!buffer)
    {
        fail();
        return NULL;
    }
    for(;;)
    {
        FRAME f = {.status = ipcReceive(buffer)};
        if(f.status == IPC_OK)
        {
            f.bytes = strlen(buffer) + 1;
            f.text = malloc(f.bytes);
            if(!f.text)
            {
                fail();
                break;
            }
            memcpy(f.text, buffer, f.bytes);
        }
        pthread_mutex_lock(&lock);
        while(!failed && full(&incoming, f.bytes))
        {
            pthread_cond_wait(&changed, &lock);
        }
        if(failed)
        {
            pthread_mutex_unlock(&lock);
            free(f.text);
            break;
        }
        push(&incoming, f);
        pthread_cond_broadcast(&changed);
        pthread_mutex_unlock(&lock);
        if(f.status == IPC_EOF || f.status == IPC_TRUNCATED || f.status == IPC_IO_ERROR)
        {
            break;
        }
    }
    free(buffer);
    return NULL;
}
static void *writer(void *unused)
{
    (void)unused;
    for(;;)
    {
        pthread_mutex_lock(&lock);
        while(!failed && !outgoing.count && !latest.text)
        {
            pthread_cond_wait(&changed, &lock);
        }
        if(failed)
        {
            pthread_mutex_unlock(&lock);
            return NULL;
        }
        FRAME f;
        if(outgoing.count)
        {
            f = pop(&outgoing);
        }
        else
        {
            f = latest;
            latest = (FRAME){0};
        }
        writing = true;
        pthread_mutex_unlock(&lock);
        IPC_STATUS status = ipcSend(f.text);
        free(f.text);
        pthread_mutex_lock(&lock);
        writing = false;
        lastProgress = sdkNowNs();
        if(status != IPC_OK)
        {
            failed = true;
        }
        pthread_cond_broadcast(&changed);
        pthread_mutex_unlock(&lock);
    }
}
bool asyncStart(void)
{
    pthread_t r, w;
    if(pthread_create(&w, NULL, writer, NULL))
    {
        return false;
    }
    pthread_detach(w);
    if(pthread_create(&r, NULL, reader, NULL))
    {
        fail();
        return false;
    }
    pthread_detach(r);
    started = true;
    return true;
}
bool asyncReceive(IPC_STATUS *status, char **frame)
{
    pthread_mutex_lock(&lock);
    if(!incoming.count)
    {
        pthread_mutex_unlock(&lock);
        return false;
    }
    FRAME f = pop(&incoming);
    pthread_cond_broadcast(&changed);
    pthread_mutex_unlock(&lock);
    *status = f.status;
    *frame = f.text;
    return true;
}
IPC_STATUS asyncSend(const char *text, bool replaceable)
{
    if(!started)
    {
        return ipcSend(text); /* Unit tests / synchronous use. */
    }
    size_t n = strlen(text);
    if(n > IPC_MAX_LINE)
    {
        return IPC_TOO_LARGE;
    }
    FRAME f = {.bytes = n + 1, .text = malloc(n + 1)};
    if(!f.text)
    {
        return IPC_IO_ERROR;
    }
    memcpy(f.text, text, f.bytes);
    pthread_mutex_lock(&lock);
    if(failed || (!replaceable && full(&outgoing, f.bytes)))
    {
        pthread_mutex_unlock(&lock);
        free(f.text);
        return IPC_IO_ERROR;
    }
    if(!writing && !outgoing.count && !latest.text)
    {
        lastProgress = sdkNowNs();
    }
    /* A reliable response may contain a newer snapshot. Do not deliver an
     * older pending snapshot after it. In-flight output always finishes first. */
    free(latest.text);
    latest = (FRAME){0};
    if(replaceable)
    {
        latest = f;
    }
    else
    {
        push(&outgoing, f);
    }
    pthread_cond_broadcast(&changed);
    pthread_mutex_unlock(&lock);
    return IPC_OK;
}
bool asyncHealthy(void)
{
    pthread_mutex_lock(&lock);
    bool ok = !failed && (!(writing || outgoing.count || latest.text) ||
        sdkNowNs() - lastProgress < STALL_NS);
    pthread_mutex_unlock(&lock);
    return ok;
}
bool asyncDrain(void)
{
    /* Shutdown never waits for a reader blocked on stdin. */
    for(;;)
    {
        pthread_mutex_lock(&lock);
        bool empty = !writing && !outgoing.count && !latest.text;
        pthread_mutex_unlock(&lock);
        if(!asyncHealthy())
        {
            return false;
        }
        if(empty)
        {
            return true;
        }
        sdkSleepMs(1);
    }
}
