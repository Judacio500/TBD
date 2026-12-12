#include "yah_game.h"
#include "../io/yah_json.h"
#include "../actions/yah_actions.h"
#include <stdlib.h>
struct YAH_GAME
{
    YAH_VTABLE *vtable;
    YAH_GAME_LOOP *loop;
};
YAH_GAME *yahOpenGame(const char *scenePath, float fps)
{
    YAH_GAME *game = calloc(1, sizeof(*game));
    if (!game)
    {
        return NULL;
    }
    YAH_DICT *world = yahParseJson(scenePath);
    game->vtable = yahCreateVTable(16);
    if (world && game->vtable && !yahRegisterActions(game->vtable))
    {
        game->loop = yahCreateGameLoop(world, game->vtable, fps);
    }
    if (!game->loop)
    {
        yahFreeDict(world);
        yahCloseGame(game);
        return NULL;
    }
    return game;
}
void yahCloseGame(YAH_GAME *game)
{
    if (game)
    {
        yahFreeGameLoop(game->loop);
        yahFreeVTable(game->vtable);
        free(game);
    }
}
YAH_GAME_LOOP *yahGameLoop(YAH_GAME *game)
{
    return game ? game->loop : NULL;
}
YAH_DICT *yahGameWorld(YAH_GAME *game)
{
    return game ? game->loop->currentWorld : NULL;
}
YAH_DICT *yahGameEntity(YAH_GAME *game, const char *name)
{
    return yahWorldGetEntity(yahGameWorld(game), name);
}
YAH_DICT *yahGameSnapshot(YAH_GAME *game)
{
    return yahGameLoopSnapshot(yahGameLoop(game));
}
int yahGameRegisterAction(YAH_GAME *game, const char *name, YAH_ACTION_FN fn)
{
    return game && !game->loop->ticking ? yahVTableRegister(game->vtable, name, fn) : -1;
}
int yahGameTick(YAH_GAME *game, float dt)
{
    if (!game || game->loop->ticking)
    {
        return -1;
    }
    yahGameLoopTick(game->loop, dt);
    return game->loop->lastError;
}
int yahGameSetFloat(YAH_GAME *game, const char *entity, const char *key, float value)
{
    return entity && key ? yahGameLoopQueueFloat(yahGameLoop(game), yahHashString(entity), yahHashString(key), value) : -1;
}
int yahGameSetInt(YAH_GAME *game, const char *entity, const char *key, int value)
{
    return entity && key ? yahGameLoopQueueInt(yahGameLoop(game), yahHashString(entity), yahHashString(key), value) : -1;
}
int yahGameSetHash(YAH_GAME *game, const char *entity, const char *key, const char *value)
{
    return entity && key && value ? yahGameLoopQueueHash(yahGameLoop(game), yahHashString(entity), yahHashString(key), yahHashString(value)) : -1;
}
int yahGameSetVec4(YAH_GAME *game, const char *entity, const char *key, const float value[4])
{
    return entity && key ? yahGameLoopQueueVec4(yahGameLoop(game), yahHashString(entity), yahHashString(key), value) : -1;
}
int yahGameSetValue(YAH_GAME *game, const char *entity, const char *key, const YAH_VALUE *value)
{
    return entity && key ? yahGameLoopQueueValue(yahGameLoop(game), yahHashString(entity), yahHashString(key), value) : -1;
}
int yahGameSetWorld(YAH_GAME *game, const char *key, const YAH_VALUE *value)
{
    return key ? yahGameLoopQueueWorldValue(yahGameLoop(game), yahHashString(key), value) : -1;
}
int yahGameSetPaused(YAH_GAME *game, int paused)
{
    return yahGameLoopSetPaused(yahGameLoop(game), paused);
}
int yahGameSpawn(YAH_GAME *game, const char *name, const YAH_DICT *prototype)
{
    return name ? yahGameLoopQueueSpawn(yahGameLoop(game), yahHashString(name), prototype) : -1;
}
int yahGameDestroy(YAH_GAME *game, const char *name)
{
    return name ? yahGameLoopQueueDestroy(yahGameLoop(game), yahHashString(name)) : -1;
}
