#ifndef YAH_RENDERER_GL_H
#define YAH_RENDERER_GL_H
#include "../../api/core/yah_types.h"
typedef void (*YAH_RENDER_FN)(YAH_DICT *entity);
typedef struct
{
    uint32_t hash;
    YAH_RENDER_FN fn;
} YAH_RENDER_VTABLE_ENTRY;
typedef struct
{
    YAH_RENDER_VTABLE_ENTRY *entries;
    int count;
    int capacity;
} YAH_RENDER_VTABLE;
YAH_RENDER_VTABLE *yahCreateRenderVTable(int capacity);
int yahRenderVTableRegister(YAH_RENDER_VTABLE *renderVt, const char *renderName, YAH_RENDER_FN fn);
void yahFreeRenderVTable(YAH_RENDER_VTABLE *renderVt);
void yahRegisterBaseRenderers(YAH_RENDER_VTABLE *renderVt);
void yahRenderQuadGL(YAH_DICT *entity);
void yahRenderCircleGL(YAH_DICT *entity);
void yahRenderMeshGL(YAH_DICT *entity);
void yahRenderCubeGL(YAH_DICT *entity);
void yahRenderMesh3DGL(YAH_DICT *entity);
int yahApplyCameraGL(YAH_DICT *camera, float aspect);
int yahRegisterRenderers(YAH_RENDER_VTABLE *renderVt);
void yahRenderWorldGL(YAH_DICT *world, YAH_RENDER_VTABLE *renderVt);
#endif
