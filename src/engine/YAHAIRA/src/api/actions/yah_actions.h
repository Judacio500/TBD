#ifndef YAH_ACTIONS_H
#define YAH_ACTIONS_H
#include "../ecs/yah_vtable.h"
void yahActionMove2D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
void yahActionMove3D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
void yahActionAccelerate2D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
void yahActionAccelerate3D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
void yahActionRotate3D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
int yahRegisterActions(YAH_VTABLE *vt);
void yahActionRotate(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
void yahActionFadeColor(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt);
void yahRegisterBaseActions(YAH_VTABLE *vt);
#endif
