#include "yah.h"
#include <GL/freeglut.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>

static YAH_GAME *game;
static YAH_RENDER_VTABLE *renderVt;
static int width = 960, height = 600, lastTime, failed, smoke;
static unsigned char keys[256];
static const float radians = 0.017453292519943295f;
static uint32_t playerHash, cameraHash, xHash, yHash, zHash, yawHash;

static void cameraFollow(YAH_DICT *readWorld, YAH_DICT *writeWorld, float dt)
{
    (void)readWorld;
    (void)dt;
    YAH_DICT *player = yahDictGetDict(writeWorld, playerHash);
    YAH_DICT *camera = yahDictGetDict(writeWorld, cameraHash);
    if (player && camera)
    {
        yahDictSetFloat(camera, xHash, yahDictNumber(player, xHash, 0));
        yahDictSetFloat(camera, yHash, yahDictNumber(player, yHash, 0) + 0.75f);
        yahDictSetFloat(camera, zHash, yahDictNumber(player, zHash, 0));
    }
}
static void collect(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    (void)writeEntity;
    (void)dt;
    const YAH_CONTACT_EVENT *event = yahPhysicsGetEvent();
    if (event && event->other == playerHash && yahGameLoopQueueDestroy(yahGameLoopActive(), event->self))
    {
        failed = 1;
    }
}
static void display(void)
{
    glClear(GL_COLOR_BUFFER_BIT | GL_DEPTH_BUFFER_BIT);
    if (yahApplyCameraGL(yahGameEntity(game, "camera"), (float)width / height))
    {
        failed = 1;
        glutLeaveMainLoop();
        return;
    }
    yahRenderWorldGL(yahGameWorld(game), renderVt);
    if (smoke)
    {
        unsigned char pixel[4] = {0};
        glReadBuffer(GL_BACK);
        glReadPixels(width/2, height/2, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
        failed = abs((int)pixel[0] - 230) > 12 || abs((int)pixel[1] - 89) > 12 || abs((int)pixel[2] - 38) > 12;
        printf("3D framebuffer: %s (%u,%u,%u)\n", failed ? "FAILED" : "OK", pixel[0], pixel[1], pixel[2]);
    }
    failed |= glGetError() != GL_NO_ERROR;
    glutSwapBuffers();
    if (smoke || failed)
    {
        glutLeaveMainLoop();
    }
}
static void reshape(int w, int h)
{
    width = w > 0 ? w : 1;
    height = h > 0 ? h : 1;
    glViewport(0, 0, width, height);
}
static void interact(void)
{
    YAH_DICT *camera = yahGameEntity(game, "camera");
    float origin[3] = {yahDictNumber(camera, xHash, 0), yahDictNumber(camera, yHash, 0), yahDictNumber(camera, zHash, 0)};
    float yaw = yahDictNumber(camera, yawHash, 0);
    float direction[3] = {-sinf(yaw*radians), 0, -cosf(yaw*radians)};
    YAH_RAY_HIT hit;
    if (yahPhysicsRaycast(yahGameWorld(game), origin, direction, 8, 2, 3, 0, &hit))
    {
        printf("Hit %08x at %.2f\n", (unsigned)hit.entity, hit.distance);
        if (yahGameLoopQueueDestroy(yahGameLoop(game), hit.entity))
        {
            failed = 1;
        }
    }
}
static void keyDown(unsigned char key, int x, int y)
{
    (void)x;
    (void)y;
    if (key == 27)
    {
        glutLeaveMainLoop();
    }
    else if (key == ' ' && !keys[key])
    {
        failed |= yahGameSetPaused(game, !yahGameLoopIsPaused(yahGameLoop(game))) != 0;
    }
    else if (key == 'e' && !keys[key])
    {
        interact();
    }
    keys[key] = 1;
}
static void keyUp(unsigned char key, int x, int y)
{
    (void)x;
    (void)y;
    keys[key] = 0;
}
static void timer(int value)
{
    (void)value;
    int now = glutGet(GLUT_ELAPSED_TIME);
    float dt = fminf(fmaxf((now - lastTime)/1000.0f, 0), 0.1f);
    lastTime = now;
    float yaw = yahDictNumber(yahGameEntity(game, "camera"), yawHash, 0);
    yaw += (keys['q'] - keys['r']) * 90.0f * dt;
    failed |= yahGameSetFloat(game, "camera", "yaw", yaw) != 0;
    float forward = (float)(keys['w'] - keys['s']), side = (float)(keys['d'] - keys['a']);
    float speed = forward && side ? 2.12132034f : 3.0f;
    float sinYaw = sinf(yaw*radians), cosYaw = cosf(yaw*radians);
    failed |= yahGameSetFloat(game, "player", "vx", speed*(side*cosYaw - forward*sinYaw)) != 0;
    failed |= yahGameSetFloat(game, "player", "vz", speed*(-side*sinYaw - forward*cosYaw)) != 0;
    failed |= yahGameTick(game, dt) != 0;
    if (failed)
    {
        glutLeaveMainLoop();
        return;
    }
    glutPostRedisplay();
    glutTimerFunc(16, timer, 0);
}
int main(int argc, char **argv)
{
    const char *path = argc > 1 ? argv[1] : "apps/test_3d/test.json";
    smoke = argc > 2 && strcmp(argv[2], "--smoke") == 0;
    playerHash = yahHashString("player"); cameraHash = yahHashString("camera");
    xHash = yahHashString("x"); yHash = yahHashString("y"); zHash = yahHashString("z"); yawHash = yahHashString("yaw");
    game = yahOpenGame(path, 60);
    renderVt = yahCreateRenderVTable(8);
    if (!game || !renderVt || yahRegisterRenderers(renderVt) || yahGameRegisterAction(game, "camera_follow", cameraFollow) || yahGameRegisterAction(game, "collect", collect))
    {
        failed = 1;
    }
    else
    {
        int glArgc = 1;
        char *glArgv[] = {argv[0], NULL};
        glutInit(&glArgc, glArgv);
        glutInitDisplayMode(GLUT_DOUBLE | GLUT_RGBA | GLUT_DEPTH);
        glutInitWindowSize(width, height);
        glutSetOption(GLUT_ACTION_ON_WINDOW_CLOSE, GLUT_ACTION_GLUTMAINLOOP_RETURNS);
        if (glutCreateWindow("YAHAIRA | WASD move | Q/R turn | E remove | SPACE pause") <= 0)
        {
            yahFreeRenderVTable(renderVt);
            yahCloseGame(game);
            return EXIT_FAILURE;
        }
        glClearColor(0.06f, 0.08f, 0.12f, 1);
        glEnable(GL_DEPTH_TEST);
        glutDisplayFunc(display);
        glutReshapeFunc(reshape);
        glutKeyboardFunc(keyDown);
        glutKeyboardUpFunc(keyUp);
        glutIgnoreKeyRepeat(1);
        lastTime = glutGet(GLUT_ELAPSED_TIME);
        if (!smoke)
        {
            glutTimerFunc(16, timer, 0);
        }
        glutMainLoop();
    }
    yahFreeRenderVTable(renderVt);
    yahCloseGame(game);
    return failed ? EXIT_FAILURE : EXIT_SUCCESS;
}
