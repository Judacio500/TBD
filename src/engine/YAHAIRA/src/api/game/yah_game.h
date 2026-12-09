#ifndef YAH_GAME_H
#define YAH_GAME_H
#include "../gameloop/gameloop.h"
typedef struct YAH_GAME YAH_GAME;
YAH_GAME *yahOpenGame(const char *scenePath, float fps);
void yahCloseGame(YAH_GAME *game);
YAH_GAME_LOOP *yahGameLoop(YAH_GAME *game);
YAH_DICT *yahGameWorld(YAH_GAME *game);
YAH_DICT *yahGameEntity(YAH_GAME *game, const char *name);
YAH_DICT *yahGameSnapshot(YAH_GAME *game);
int yahGameRegisterAction(YAH_GAME *game, const char *name, YAH_ACTION_FN fn);
int yahGameTick(YAH_GAME *game, float dt);
int yahGameSetFloat(YAH_GAME *game, const char *entity, const char *key, float value);
int yahGameSetInt(YAH_GAME *game, const char *entity, const char *key, int value);
int yahGameSetHash(YAH_GAME *game, const char *entity, const char *key, const char *value);
int yahGameSetVec4(YAH_GAME *game, const char *entity, const char *key, const float value[4]);
int yahGameSetValue(YAH_GAME *game, const char *entity, const char *key, const YAH_VALUE *value);
int yahGameSetWorld(YAH_GAME *game, const char *key, const YAH_VALUE *value);
int yahGameSetPaused(YAH_GAME *game, int paused);
int yahGameSpawn(YAH_GAME *game, const char *name, const YAH_DICT *prototype);
int yahGameDestroy(YAH_GAME *game, const char *name);
#endif
