#include "yah_renderer_gl.h"
#include "../../api/core/yah_hash.h"
#include <stdlib.h>
#include <limits.h>
#include <math.h>
#if defined(_WIN32) && !defined(YAH_TEST_GL)
#include <windows.h>
#endif
#include <GL/gl.h>

YAH_RENDER_VTABLE *yahCreateRenderVTable(int capacity)
{
    YAH_RENDER_VTABLE *renderVt = calloc(1, sizeof(*renderVt));
    if (!renderVt)
    {
        return NULL;
    }
    renderVt->capacity = capacity > 0 ? capacity : 8;
    renderVt->entries = calloc((size_t)renderVt->capacity, sizeof(*renderVt->entries));
    if (!renderVt->entries)
    {
        free(renderVt);
        return NULL;
    }
    return renderVt;
}
int yahRenderVTableRegister(YAH_RENDER_VTABLE *renderVt, const char *renderName, YAH_RENDER_FN fn)
{
    if (!renderVt || !renderName || !fn)
    {
        return -1;
    }
    uint32_t hash = yahHashString(renderName);
    for (int i = 0; i < renderVt->count; i++)
    {
        if (renderVt->entries[i].hash == hash)
        {
            renderVt->entries[i].fn = fn;
            return 0;
        }
    }
    if (renderVt->count == renderVt->capacity)
    {
        if (renderVt->capacity > INT_MAX / 2 || (size_t)renderVt->capacity * 2 > SIZE_MAX / sizeof(*renderVt->entries))
        {
            return -1;
        }
        int capacity = renderVt->capacity * 2;
        YAH_RENDER_VTABLE_ENTRY *entries = realloc(renderVt->entries, (size_t)capacity * sizeof(*entries));
        if (!entries)
        {
            return -1;
        }
        renderVt->entries = entries;
        renderVt->capacity = capacity;
    }
    renderVt->entries[renderVt->count++] = (YAH_RENDER_VTABLE_ENTRY){hash, fn};
    return 0;
}
void yahFreeRenderVTable(YAH_RENDER_VTABLE *renderVt)
{
    if (renderVt)
    {
        free(renderVt->entries);
        free(renderVt);
    }
}
void yahRenderQuadGL(YAH_DICT *entity)
{
    static _Thread_local uint32_t sizeHash;
    if (!sizeHash)
    {
        sizeHash = yahHashString("size");
    }
    static _Thread_local uint32_t widthHash, heightHash;
    if (!widthHash)
    {
        widthHash = yahHashString("width");
        heightHash = yahHashString("height");
    }
    float size = yahDictNumber(entity, sizeHash, -1);
    float w = yahDictNumber(entity, widthHash, size) * 0.5f;
    float h = yahDictNumber(entity, heightHash, size) * 0.5f;
    if (!isfinite(w) || !isfinite(h) || w < 0 || h < 0)
    {
        return;
    }
    glBegin(GL_QUADS);
    glVertex2f(-w, -h);
    glVertex2f(w, -h);
    glVertex2f(w, h);
    glVertex2f(-w, h);
    glEnd();
}
void yahRenderCircleGL(YAH_DICT *entity)
{
    static _Thread_local uint32_t radiusHash, segmentsHash;
    if (!radiusHash)
    {
        radiusHash = yahHashString("radius");
        segmentsHash = yahHashString("segments");
    }
    float radius = yahDictNumber(entity, radiusHash, -1);
    if (!isfinite(radius) || radius < 0)
    {
        return;
    }
    int count = yahDictInteger(entity, segmentsHash, 24);
    if (count < 3 || count > 4096)
    {
        return;
    }
    glBegin(GL_POLYGON);
    for (int i = 0; i < count; i++)
    {
        float angle = 6.283185307179586f * (float)i / (float)count;
        glVertex2f(radius * cosf(angle), radius * sinf(angle));
    }
    glEnd();
}
void yahRenderMeshGL(YAH_DICT *entity)
{
    static _Thread_local uint32_t verticesHash, wireframeHash;
    if (!verticesHash)
    {
        verticesHash = yahHashString("vertices");
        wireframeHash = yahHashString("wireframe");
    }
    int count = 0;
    YAH_VALUE *vertices = yahDictGetArray(entity, verticesHash, &count);
    int lines = yahDictInteger(entity, wireframeHash, 0) == 1;
    if (!vertices || count < (lines ? 2 : 3))
    {
        return;
    }
    for (int i = 0; i < count; i++)
    {
        if (vertices[i].type != YAH_TYPE_VEC4 || !isfinite(vertices[i].data.vec[0]) || !isfinite(vertices[i].data.vec[1]))
        {
            return;
        }
    }
    /* Solid meshes represent one convex polygon in local XY coordinates. */
    glBegin(lines ? GL_LINE_LOOP : GL_POLYGON);
    for (int i = 0; i < count; i++)
    {
        glVertex2f(vertices[i].data.vec[0], vertices[i].data.vec[1]);
    }
    glEnd();
}
void yahRenderCubeGL(YAH_DICT *entity)
{
    static _Thread_local uint32_t sizeHash, widthHash, heightHash, depthHash;
    if (!sizeHash)
    {
        sizeHash = yahHashString("size");
        widthHash = yahHashString("width");
        heightHash = yahHashString("height");
        depthHash = yahHashString("depth");
    }
    float size = yahDictNumber(entity, sizeHash, -1);
    float half[3] = {yahDictNumber(entity, widthHash, size) * 0.5f,
        yahDictNumber(entity, heightHash, size) * 0.5f, yahDictNumber(entity, depthHash, size) * 0.5f};
    for (int i = 0; i < 3; i++)
    {
        if (!isfinite(half[i]) || half[i] < 0)
        {
            return;
        }
    }
    static const int corners[8][3] = {{-1,-1,-1},{1,-1,-1},{1,1,-1},{-1,1,-1},
        {-1,-1,1},{1,-1,1},{1,1,1},{-1,1,1}};
    static const int faces[6][4] = {{3,2,1,0},{4,5,6,7},{0,1,5,4},{3,7,6,2},{0,4,7,3},{1,2,6,5}};
    glBegin(GL_QUADS);
    for (int i = 0; i < 6; i++)
    {
        for (int j = 0; j < 4; j++)
        {
            const int *c = corners[faces[i][j]];
            glVertex3f(c[0]*half[0], c[1]*half[1], c[2]*half[2]);
        }
    }
    glEnd();
}
void yahRenderMesh3DGL(YAH_DICT *entity)
{
    static _Thread_local uint32_t verticesHash, wireframeHash;
    if (!verticesHash)
    {
        verticesHash = yahHashString("vertices");
        wireframeHash = yahHashString("wireframe");
    }
    int count = 0;
    YAH_VALUE *vertices = yahDictGetArray(entity, verticesHash, &count);
    int lines = yahDictInteger(entity, wireframeHash, 0);
    if (!vertices || count < 3 || count % 3)
    {
        return;
    }
    for (int i = 0; i < count; i++)
    {
        if (vertices[i].type != YAH_TYPE_VEC4 || !isfinite(vertices[i].data.vec[0]) ||
            !isfinite(vertices[i].data.vec[1]) || !isfinite(vertices[i].data.vec[2]))
        {
            return;
        }
    }
    if (!lines)
    {
        glBegin(GL_TRIANGLES);
    }
    for (int i = 0; i < count; i += 3)
    {
        if (lines)
        {
            glBegin(GL_LINE_LOOP);
        }
        for (int j = i; j < i + 3; j++)
        {
            float *v = vertices[j].data.vec;
            glVertex3f(v[0], v[1], v[2]);
        }
        if (lines)
        {
            glEnd();
        }
    }
    if (!lines)
    {
        glEnd();
    }
}
int yahApplyCameraGL(YAH_DICT *camera, float aspect)
{
    static _Thread_local uint32_t xHash, yHash, zHash, pitchHash, yawHash, rollHash, fovHash, nearHash, farHash, modeHash, orthoHash, heightHash;
    if (!xHash)
    {
        xHash = yahHashString("x"); yHash = yahHashString("y"); zHash = yahHashString("z");
        pitchHash = yahHashString("pitch"); yawHash = yahHashString("yaw"); rollHash = yahHashString("roll");
        fovHash = yahHashString("fov"); nearHash = yahHashString("near"); farHash = yahHashString("far");
        modeHash = yahHashString("projection"); orthoHash = yahHashString("orthographic"); heightHash = yahHashString("height");
    }
    if (!camera || !isfinite(aspect) || aspect <= 0)
    {
        return -1;
    }
    float nearPlane = yahDictNumber(camera, nearHash, 0.1f), farPlane = yahDictNumber(camera, farHash, 1000);
    float fov = yahDictNumber(camera, fovHash, 60), height = yahDictNumber(camera, heightHash, 10);
    float x = yahDictNumber(camera, xHash, 0), y = yahDictNumber(camera, yHash, 0), z = yahDictNumber(camera, zHash, 0);
    float pitch = yahDictNumber(camera, pitchHash, 0), yaw = yahDictNumber(camera, yawHash, 0), roll = yahDictNumber(camera, rollHash, 0);
    uint32_t *mode = yahDictGetHash(camera, modeHash);
    int ortho = mode && *mode == orthoHash;
    if (!isfinite(nearPlane) || !isfinite(farPlane) || farPlane <= nearPlane || !isfinite(x) || !isfinite(y) || !isfinite(z) ||
        !isfinite(pitch) || !isfinite(yaw) || !isfinite(roll) ||
        (ortho ? (!isfinite(height) || height <= 0) : (nearPlane <= 0 || !isfinite(fov) || fov <= 0 || fov >= 180)))
    {
        return -1;
    }
    glMatrixMode(GL_PROJECTION);
    glLoadIdentity();
    if (ortho)
    {
        double h = height * 0.5;
        glOrtho(-h*aspect, h*aspect, -h, h, nearPlane, farPlane);
    }
    else
    {
        double h = nearPlane * tan(fov * 0.008726646259971648);
        glFrustum(-h*aspect, h*aspect, -h, h, nearPlane, farPlane);
    }
    glMatrixMode(GL_MODELVIEW);
    glLoadIdentity();
    glRotatef(-roll, 0, 0, 1);
    glRotatef(-pitch, 1, 0, 0);
    glRotatef(-yaw, 0, 1, 0);
    glTranslatef(-x, -y, -z);
    return 0;
}
int yahRegisterRenderers(YAH_RENDER_VTABLE *renderVt)
{
    return yahRenderVTableRegister(renderVt, "quad", yahRenderQuadGL) ||
        yahRenderVTableRegister(renderVt, "circle", yahRenderCircleGL) ||
        yahRenderVTableRegister(renderVt, "mesh", yahRenderMeshGL) ||
        yahRenderVTableRegister(renderVt, "cube", yahRenderCubeGL) ||
        yahRenderVTableRegister(renderVt, "mesh_3d", yahRenderMesh3DGL) ? -1 : 0;
}
void yahRegisterBaseRenderers(YAH_RENDER_VTABLE *renderVt)
{
    yahRegisterRenderers(renderVt);
}
void yahRenderWorldGL(YAH_DICT *world, YAH_RENDER_VTABLE *renderVt)
{
    if (!world)
    {
        return;
    }
    static _Thread_local uint32_t xHash, yHash, zHash, angleHash, pitchHash, yawHash, rollHash, colorHash, renderTypeHash, cameraHash, enabledHash, visibleHash;
    if (!xHash)
    {
        xHash = yahHashString("x"); yHash = yahHashString("y"); zHash = yahHashString("z");
        angleHash = yahHashString("angle"); pitchHash = yahHashString("pitch"); yawHash = yahHashString("yaw"); rollHash = yahHashString("roll");
        colorHash = yahHashString("color"); renderTypeHash = yahHashString("render_type");
        cameraHash = yahHashString("camera"); enabledHash = yahHashString("enabled"); visibleHash = yahHashString("visible");
    }
    for (int i = 0; i < world->count; i++)
    {
        if (world->entries[i].key == cameraHash || world->entries[i].value.type != YAH_TYPE_DICT)
        {
            continue;
        }
        YAH_DICT *entity = world->entries[i].value.data.dict;
        float x, y, z = yahDictNumber(entity, zHash, 0);
        if (!yahDictInteger(entity, enabledHash, 1) || !yahDictInteger(entity, visibleHash, 1) ||
            !yahDictReadFloat(entity, xHash, &x) || !yahDictReadFloat(entity, yHash, &y) || !isfinite(x) || !isfinite(y) || !isfinite(z))
        {
            continue;
        }
        float angle = yahDictNumber(entity, angleHash, 0), pitch = yahDictNumber(entity, pitchHash, 0), yaw = yahDictNumber(entity, yawHash, 0);
        float roll = yahDictNumber(entity, rollHash, 0), *color = yahDictGetVec4(entity, colorHash);
        uint32_t *type = yahDictGetHash(entity, renderTypeHash);
        YAH_RENDER_FN fn = yahRenderQuadGL;
        if (type && renderVt)
        {
            for (int j = 0; j < renderVt->count; j++)
            {
                if (renderVt->entries[j].hash == *type)
                {
                    fn = renderVt->entries[j].fn;
                    break;
                }
            }
        }
        glPushMatrix();
        glTranslatef(x, y, z);
        if (isfinite(yaw) && yaw)
        {
            glRotatef(yaw, 0, 1, 0);
        }
        if (isfinite(pitch) && pitch)
        {
            glRotatef(pitch, 1, 0, 0);
        }
        if (isfinite(angle) && isfinite(roll) && angle + roll)
        {
            glRotatef(angle + roll, 0, 0, 1);
        }
        if (color)
        {
            glColor4f(color[0], color[1], color[2], color[3]);
        }
        else
        {
            glColor4f(1, 1, 1, 1);
        }
        fn(entity);
        glPopMatrix();
    }
}
