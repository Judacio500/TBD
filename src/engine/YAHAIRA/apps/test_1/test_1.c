#include "yah.h"
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
#ifdef YAH_OPENGL_DEMO
#include <GL/freeglut.h>
#endif

static uint32_t playerHash, xHash, yHash, vxHash, vyHash, angleHash;
static uint32_t followerHash, boxHash, circleHash, meshHash, fadeHash, colorHash;

static void initHashes(void)
{
    playerHash = yahHashString("player");
    xHash = yahHashString("x");
    yHash = yahHashString("y");
    vxHash = yahHashString("vx");
    vyHash = yahHashString("vy");
    angleHash = yahHashString("angle");
    followerHash = yahHashString("follower");
    boxHash = yahHashString("box");
    circleHash = yahHashString("circle");
    meshHash = yahHashString("mesh");
    fadeHash = yahHashString("fade");
    colorHash = yahHashString("color");
}

static void followPlayer(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    static uint32_t speedHash, targetHash, distanceHash;
    if (!speedHash)
    {
        speedHash = yahHashString("speed");
        targetHash = yahHashString("target");
        distanceHash = yahHashString("stop_distance");
    }
    uint32_t *target = yahDictGetHash(writeEntity, targetHash);
    YAH_DICT *player = target ? yahDictGetDict(readWorld, *target) : NULL;
    float px, py, x, y, speed;
    if (!yahDictReadFloat(player, xHash, &px) || !yahDictReadFloat(player, yHash, &py) ||
        !yahDictReadFloat(writeEntity, xHash, &x) || !yahDictReadFloat(writeEntity, yHash, &y) ||
        !yahDictReadFloat(writeEntity, speedHash, &speed))
    {
        return;
    }
    float dx = px - x, dy = py - y;
    float distance = hypotf(dx, dy);
    float stop = yahDictNumber(writeEntity, distanceHash, 0);
    if (distance > stop && distance > 0)
    {
        float step = fminf(speed * dt, distance - stop);
        yahDictSetFloat(writeEntity, xHash, x + dx / distance * step);
        yahDictSetFloat(writeEntity, yHash, y + dy / distance * step);
    }
}

static void contactStatus(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    (void)dt;
    const YAH_CONTACT_EVENT *event = yahPhysicsGetEvent();
    if (event && (event->other == boxHash || event->other == circleHash))
    {
        uint32_t key = yahHashString(event->other == boxHash ? "box_contact" : "circle_contact");
        yahDictSetInt(writeEntity, key, event->phase != YAH_CONTACT_EXIT);
    }
}

static YAH_GAME_LOOP *createScene(const char *path, YAH_VTABLE **vt)
{
    YAH_DICT *world = yahParseJson(path);
    *vt = yahCreateVTable(8);
    if (world && *vt)
    {
        if (!yahRegisterActions(*vt) && !yahVTableRegister(*vt, "follow_player", followPlayer) &&
            !yahVTableRegister(*vt, "contact_status", contactStatus))
        {
            YAH_GAME_LOOP *loop = yahCreateGameLoop(world, *vt, 60.0f);
            if (loop)
            {
                return loop;
            }
        }
    }
    yahFreeDict(world);
    yahFreeVTable(*vt);
    *vt = NULL;
    return NULL;
}

static int advanceScene(YAH_GAME_LOOP *loop, float vx, float vy, float dt)
{
    if (yahGameLoopQueueFloat(loop, playerHash, vxHash, vx) ||
        yahGameLoopQueueFloat(loop, playerHash, vyHash, vy))
    {
        return 0;
    }
    yahGameLoopTick(loop, dt);
    return !loop->lastError;
}

static int nearValue(const float *value, float expected)
{
    return value && fabsf(*value - expected) < 0.01f;
}

static int verifySimulation(const char *path)
{
    YAH_VTABLE *vt = NULL;
    YAH_GAME_LOOP *loop = createScene(path, &vt);
    if (!loop)
    {
        fprintf(stderr, "Cannot load scene: %s\n", path);
        return 0;
    }
    int ok = 1;
    for (int i = 0; i < 60 && ok; i++)
    {
        ok = advanceScene(loop, 5, 0, loop->fixedDeltaTime);
    }
    YAH_DICT *player = yahDictGetDict(loop->currentWorld, playerHash);
    YAH_DICT *mesh = yahDictGetDict(loop->currentWorld, meshHash);
    YAH_DICT *fade = yahDictGetDict(loop->currentWorld, fadeHash);
    YAH_DICT *follower = yahDictGetDict(loop->currentWorld, followerHash);
    float *alpha = yahDictGetVec4(fade, colorHash);
    ok = ok && nearValue(yahDictGetFloat(player, xHash), -1.5f) &&
        yahDictInteger(player, yahHashString("box_contact"), 0) &&
        nearValue(yahDictGetFloat(mesh, angleHash), 90) && alpha && fabsf(alpha[3] - 0.5f) < 0.01f &&
        yahDictNumber(follower, yHash, 2) < 1.99f;
    ok = ok && !yahGameLoopSetPaused(loop, 1) && advanceScene(loop, 5, 0, loop->fixedDeltaTime);
    ok = ok && yahGameLoopIsPaused(loop) && nearValue(yahDictGetFloat(yahDictGetDict(loop->currentWorld, meshHash), angleHash), 90);
    ok = ok && !yahGameLoopSetPaused(loop, 0) && !yahGameLoopQueueFloat(loop, playerHash, xHash, 4);
    for (int i = 0; i < 12 && ok; i++)
    {
        ok = advanceScene(loop, 5, 0, loop->fixedDeltaTime);
    }
    player = yahDictGetDict(loop->currentWorld, playerHash);
    ok = ok && nearValue(yahDictGetFloat(player, xHash), 5) &&
        yahDictInteger(player, yahHashString("circle_contact"), 0) &&
        !yahDictInteger(player, yahHashString("box_contact"), 0);
    yahFreeGameLoop(loop);
    yahFreeVTable(vt);
    puts(ok ? "simulation: OK (native collision, trigger, pause, rotation, fade, follower)" : "simulation: FAILED");
    return ok;
}

#ifdef YAH_OPENGL_DEMO
static YAH_GAME_LOOP *gameLoop;
static YAH_VTABLE *actionVt;
static YAH_RENDER_VTABLE *renderVt;
static unsigned char keys[256], arrows[256];
static int lastTime, failed, smoke, windowId;
static int viewportWidth = 960, viewportHeight = 600;
static float halfWidth = 8.0f, halfHeight = 5.0f;

static void renderDiamond(YAH_DICT *entity)
{
    static uint32_t sizeHash;
    if (!sizeHash)
    {
        sizeHash = yahHashString("size");
    }
    float size = yahDictNumber(entity, sizeHash, 0);
    if (!isfinite(size) || size <= 0.0f)
    {
        return;
    }
    float half = size * 0.5f;
    glBegin(GL_QUADS);
    glVertex2f(0, half);
    glVertex2f(-half, 0);
    glVertex2f(0, -half);
    glVertex2f(half, 0);
    glEnd();
}

static void drawText(float x, float y, const char *text)
{
    glRasterPos2f(x, y);
    while (*text)
    {
        glutBitmapCharacter(GLUT_BITMAP_8_BY_13, (unsigned char)*text++);
    }
}

static void reshape(int width, int height)
{
    viewportWidth = width > 0 ? width : 1;
    viewportHeight = height > 0 ? height : 1;
    float aspect = (float)viewportWidth / viewportHeight;
    halfWidth = fmaxf(8.0f, 5.0f * aspect);
    halfHeight = halfWidth / aspect;
    glViewport(0, 0, viewportWidth, viewportHeight);
    glMatrixMode(GL_PROJECTION);
    glLoadIdentity();
    glOrtho(-halfWidth, halfWidth, -halfHeight, halfHeight, -1, 1);
    glMatrixMode(GL_MODELVIEW);
}

static int pixelMatches(float x, float y, int r, int g, int b)
{
    unsigned char pixel[4] = {0};
    int sx = (int)((x + halfWidth) / (2 * halfWidth) * viewportWidth);
    int sy = (int)((y + halfHeight) / (2 * halfHeight) * viewportHeight);
    glReadBuffer(GL_BACK);
    glReadPixels(sx, sy, 1, 1, GL_RGBA, GL_UNSIGNED_BYTE, pixel);
    return abs((int)pixel[0] - r) < 12 && abs((int)pixel[1] - g) < 12 &&
        abs((int)pixel[2] - b) < 12;
}

static int nearbyPixelMatches(float x, float y, int r, int g, int b)
{
    float dx = 2 * halfWidth / viewportWidth;
    float dy = 2 * halfHeight / viewportHeight;
    for (int i = -2; i <= 2; i++)
    {
        for (int j = -2; j <= 2; j++)
        {
            if (pixelMatches(x + i * dx, y + j * dy, r, g, b))
            {
                return 1;
            }
        }
    }
    return 0;
}

static void display(void)
{
    glClear(GL_COLOR_BUFFER_BIT);
    glMatrixMode(GL_MODELVIEW);
    glLoadIdentity();
    YAH_DICT *world = gameLoop->currentWorld;
    YAH_DICT *player = yahDictGetDict(world, playerHash);
    int aabb = yahDictInteger(player, yahHashString("box_contact"), 0);
    int circle = yahDictInteger(player, yahHashString("circle_contact"), 0);

    yahRenderWorldGL(world, renderVt);
    if (smoke)
    {
        int pixelsOk = pixelMatches(-5, -2, 51, 191, 255) &&
            pixelMatches(0, -2, 64, 230, 89) &&
            pixelMatches(5, -2, 255, 89, 51) &&
            pixelMatches(-5, 2, 255, 166, 38) &&
            pixelMatches(5, 2, 217, 102, 255) &&
            nearbyPixelMatches(0, 1.2f, 255, 217, 64);
        failed = !pixelsOk || glGetError() != GL_NO_ERROR;
        printf("OpenGL framebuffer: %s\n", failed ? "FAILED" : "OK (quad, circle, wireframe mesh, custom diamond)");
        glutSwapBuffers();
        glutLeaveMainLoop();
        return;
    }
    glColor4f(0.85f, 0.9f, 1.0f, 1.0f);
    drawText(-halfWidth + 0.3f, halfHeight - 0.45f, "YAH | WASD / arrows: move | SPACE: pause | ESC: exit");
    drawText(-5.8f, -3.4f, "PLAYER");
    drawText(-0.6f, -3.4f, "AABB");
    drawText(4.3f, -3.4f, "CIRCLE");
    drawText(-1.1f, 0.4f, "MESH / ROTATE");
    drawText(4.2f, 0.4f, "FADE");
    glColor4f(aabb || circle ? 0.35f : 0.85f, 1.0f, 0.45f, 1.0f);
    char status[120];
    snprintf(status, sizeof(status), "AABB: %s | CIRCLE: %s | %s", aabb ? "HIT" : "NO", circle ? "HIT" : "NO", yahGameLoopIsPaused(gameLoop) ? "PAUSED" : "RUNNING");
    drawText(-halfWidth + 0.3f, -halfHeight + 0.4f, status);
    if (glGetError() != GL_NO_ERROR)
    {
        failed = 1;
        fprintf(stderr, "OpenGL error\n");
        glutLeaveMainLoop();
    }
    glutSwapBuffers();
}

static void timer(int value)
{
    (void)value;
    int now = glutGet(GLUT_ELAPSED_TIME);
    float dt = fminf(fmaxf((now - lastTime) / 1000.0f, 0.0f), 0.1f);
    lastTime = now;
    float vx = (float)((keys['d'] || arrows[GLUT_KEY_RIGHT]) - (keys['a'] || arrows[GLUT_KEY_LEFT]));
    float vy = (float)((keys['w'] || arrows[GLUT_KEY_UP]) - (keys['s'] || arrows[GLUT_KEY_DOWN]));
    float speed = vx && vy ? 3.535534f : 5.0f;
    if (!advanceScene(gameLoop, vx * speed, vy * speed, dt))
    {
        failed = 1;
        fprintf(stderr, "Simulation tick failed\n");
        glutLeaveMainLoop();
        return;
    }
    glutPostRedisplay();
    glutTimerFunc(16, timer, 0);
}

static unsigned char normalizeKey(unsigned char key)
{
    return key >= 'A' && key <= 'Z' ? (unsigned char)(key + 'a' - 'A') : key;
}

static void keyDown(unsigned char key, int x, int y)
{
    (void)x;
    (void)y;
    key = normalizeKey(key);
    if (key == 27)
    {
        glutLeaveMainLoop();
    }
    if (key == ' ' && !keys[key])
    {
        if (yahGameLoopSetPaused(gameLoop, !yahGameLoopIsPaused(gameLoop)))
        {
            failed = 1;
            glutLeaveMainLoop();
        }
    }
    keys[key] = 1;
}

static void keyUp(unsigned char key, int x, int y)
{
    (void)x;
    (void)y;
    keys[normalizeKey(key)] = 0;
}

static void specialDown(int key, int x, int y)
{
    (void)x;
    (void)y;
    if (key >= 0 && key < 256)
    {
        arrows[key] = 1;
    }
}

static void specialUp(int key, int x, int y)
{
    (void)x;
    (void)y;
    if (key >= 0 && key < 256)
    {
        arrows[key] = 0;
    }
}

static int runGraphics(const char *path, char *program)
{
    gameLoop = createScene(path, &actionVt);
    renderVt = yahCreateRenderVTable(8);
    if (!gameLoop || !renderVt)
    {
        failed = 1;
    }
    else
    {
        if (yahRegisterRenderers(renderVt) || yahRenderVTableRegister(renderVt, "diamond", renderDiamond))
        {
            failed = 1;
        }
    }
    if (!failed)
    {
        int argc = 1;
        char *argv[] = {program, NULL};
        glutInit(&argc, argv);
        glutInitDisplayMode(GLUT_DOUBLE | GLUT_RGBA);
        glutInitWindowSize(viewportWidth, viewportHeight);
        glutSetOption(GLUT_ACTION_ON_WINDOW_CLOSE, GLUT_ACTION_GLUTMAINLOOP_RETURNS);
        windowId = glutCreateWindow("YAHAIRA - OpenGL integration test");
        if (windowId <= 0)
        {
            failed = 1;
        }
        else
        {
            glClearColor(0.06f, 0.08f, 0.12f, 1.0f);
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glutDisplayFunc(display);
            glutReshapeFunc(reshape);
            glutKeyboardFunc(keyDown);
            glutKeyboardUpFunc(keyUp);
            glutSpecialFunc(specialDown);
            glutSpecialUpFunc(specialUp);
            glutIgnoreKeyRepeat(1);
            lastTime = glutGet(GLUT_ELAPSED_TIME);
            if (!smoke)
            {
                glutTimerFunc(16, timer, 0);
            }
            glutMainLoop();
        }
    }
    yahFreeRenderVTable(renderVt);
    yahFreeGameLoop(gameLoop);
    yahFreeVTable(actionVt);
    return failed ? EXIT_FAILURE : EXIT_SUCCESS;
}
#endif

int main(int argc, char **argv)
{
    const char *path = argc > 1 ? argv[1] : "apps/test_1/test.json";
    initHashes();
    if (!verifySimulation(path))
    {
        return EXIT_FAILURE;
    }
#ifdef YAH_OPENGL_DEMO
    smoke = argc > 2 && strcmp(argv[2], "--smoke") == 0;
    return runGraphics(path, argv[0]);
#else
    (void)argc;
    puts("Headless build. Define YAH_OPENGL_DEMO and link the real renderer + FreeGLUT for the window.");
    return EXIT_SUCCESS;
#endif
}
