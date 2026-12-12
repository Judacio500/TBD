#include "yah.h"
#include <GL/gl.h>
#include <assert.h>
#include <math.h>
#include <stdio.h>
static int pushes, pops, vertices, begins, ends, customCalls;
static unsigned int lastMode;
static int orthos, frustums;
static double planes[2], horizontal[2], vertical[2];
void glBegin(unsigned int mode)
{
    begins++;
    lastMode = mode;
}
void glEnd(void)
{
    ends++;
}
void glVertex2f(float x, float y)
{
    (void)x;
    (void)y;
    vertices++;
}
void glPushMatrix(void)
{
    pushes++;
}
void glPopMatrix(void)
{
    pops++;
}
void glTranslatef(float x, float y, float z)
{
    (void)x;
    (void)y;
    (void)z;
}
void glRotatef(float angle, float x, float y, float z)
{
    (void)angle;
    (void)x;
    (void)y;
    (void)z;
}
void glColor4f(float r, float g, float b, float a)
{
    (void)r;
    (void)g;
    (void)b;
    (void)a;
}
void glVertex3f(float x, float y, float z)
{
    (void)x;
    (void)y;
    (void)z;
    vertices++;
}
void glMatrixMode(unsigned int mode)
{
    (void)mode;
}
void glLoadIdentity(void)
{
}
static void projection(double l, double r, double b, double t, double n, double f)
{
    horizontal[0] = l; horizontal[1] = r;
    vertical[0] = b; vertical[1] = t;
    planes[0] = n; planes[1] = f;
}
void glOrtho(double l, double r, double b, double t, double n, double f)
{
    orthos++;
    projection(l, r, b, t, n, f);
}
void glFrustum(double l, double r, double b, double t, double n, double f)
{
    frustums++;
    projection(l, r, b, t, n, f);
}
static void testCamera(void)
{
    YAH_DICT *camera = yahParseJsonString("{\"projection\":\"perspective\",\"near\":0.5,\"far\":100,\"fov\":90}");
    assert(camera && !yahApplyCameraGL(camera, 2));
    assert(frustums == 1 && orthos == 0);
    assert(planes[0] == 0.5 && planes[1] == 100);
    assert(fabs(horizontal[1] - 1) < 1e-6 && fabs(vertical[1] - 0.5) < 1e-6);
    assert(!yahDictSetHash(camera, yahHashString("projection"), yahHashString("orthographic")));
    assert(!yahDictSetInt(camera, yahHashString("height"), 8));
    assert(!yahDictSetInt(camera, yahHashString("near"), -1));
    assert(!yahApplyCameraGL(camera, 2));
    assert(orthos == 1 && frustums == 1 && planes[0] == -1 && planes[1] == 100);
    assert(horizontal[0] == -8 && horizontal[1] == 8 && vertical[0] == -4 && vertical[1] == 4);
    assert(yahApplyCameraGL(camera, 0) == -1);
    assert(!yahDictSetInt(camera, yahHashString("far"), -2));
    assert(yahApplyCameraGL(camera, 2) == -1);
    assert(orthos == 1 && frustums == 1);
    yahFreeDict(camera);
}
static void custom(YAH_DICT *entity)
{
    assert(entity);
    customCalls++;
}
int main(void)
{
    YAH_DICT *world = yahParseJsonString("{\"q\":{\"x\":0,\"y\":0,\"size\":2,\"render_type\":\"unknown\"},\"c\":{\"x\":0,\"y\":0,\"radius\":1,\"render_type\":\"circle\"},\"m\":{\"x\":0,\"y\":0,\"render_type\":\"mesh\",\"wireframe\":1,\"vertices\":[[0,0,0,1],[1,0,0,1],[0,1,0,1]]},\"custom\":{\"x\":0,\"y\":0,\"render_type\":\"custom\"}}");
    YAH_RENDER_VTABLE *vt = yahCreateRenderVTable(1);
    assert(world && vt);
    yahRegisterBaseRenderers(vt);
    assert(yahRenderVTableRegister(vt, "custom", custom) == 0);
    yahRenderWorldGL(world, vt);
    assert(pushes == 4 && pops == 4 && begins == 3 && ends == 3);
    assert(vertices == 4 + 24 + 3 && customCalls == 1 && lastMode == GL_LINE_LOOP);
    YAH_DICT *scene = yahParseJsonString("{\"cube\":{\"x\":0,\"y\":0,\"z\":0,\"size\":2,\"render_type\":\"cube\"},\"mesh\":{\"x\":0,\"y\":0,\"render_type\":\"mesh_3d\",\"vertices\":[[0,0,0,1],[1,0,0,1],[0,1,0,1]]}}");
    assert(scene);
    yahRenderWorldGL(scene, vt);
    assert(pushes == 6 && pops == 6 && begins == 5 && ends == 5);
    assert(vertices == 4 + 24 + 3 + 24 + 3 && lastMode == GL_TRIANGLES);
    yahFreeDict(scene);
    testCamera();
    yahFreeRenderVTable(vt);
    yahFreeDict(world);
    puts("renderer: OK (mock OpenGL)");
    return 0;
}
