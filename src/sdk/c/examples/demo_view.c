/* Optional graphical demo for the C01 demo_game.c. No local simulation. */
#include "view_adapter.h"
#include "api/core/yah_hash.h"
#include <GL/freeglut.h>
#include <math.h>
#include <stdio.h>
#include <stdlib.h>
#include <string.h>
static VIEW view;
static bool keys[256];
static uint32_t ownHash;
static void down(unsigned char key,int x,int y) { (void)x; (void)y; keys[key] = true; if(key == 27) glutLeaveMainLoop(); }
static void up(unsigned char key,int x,int y) { (void)x; (void)y; keys[key] = false; }
static void closeWindow(void) { glutLeaveMainLoop(); }
static void display(void)
{
    glClear(GL_COLOR_BUFFER_BIT);
    glMatrixMode(GL_MODELVIEW);
    glLoadIdentity();
    const YAH_DICT *world = viewWorld(&view);
    if(world)
    {
        for(int i=0;i<world->count;i++)
        {
            const YAH_ENTRY *entry = &world->entries[i];
            if(entry->value.type != YAH_TYPE_DICT) continue;
            YAH_DICT *entity = entry->value.data.dict;
            float x,y;
            if(!yahDictReadFloat(entity,yahHashString("x"),&x) || !yahDictReadFloat(entity,yahHashString("y"),&y)) continue;
            if(!isfinite(x) || !isfinite(y)) continue;
            if(entry->key == ownHash) glColor3f(0.2f,0.9f,0.5f); else glColor3f(0.4f,0.6f,1.0f);
            glPushMatrix(); glTranslatef(x,y,0.0f);
            glBegin(GL_QUADS);
            glVertex2f(-0.18f,-0.18f); glVertex2f(0.18f,-0.18f); glVertex2f(0.18f,0.18f); glVertex2f(-0.18f,0.18f);
            glEnd(); glPopMatrix();
        }
    }
    glutSwapBuffers();
}
static void reshape(int w,int h)
{
    glViewport(0,0,w,h);
    glMatrixMode(GL_PROJECTION); glLoadIdentity(); glOrtho(-10,10,-10,10,-1,1);
    glMatrixMode(GL_MODELVIEW);
}
static void timer(int unused)
{
    (void)unused;
    if(!viewPoll(&view,NULL,NULL)) { glutLeaveMainLoop(); return; }
    cJSON *p = cJSON_CreateObject();
    bool ok = p && cJSON_AddNumberToObject(p,"move_x",(keys['d']||keys['D'])-(keys['a']||keys['A'])) &&
        cJSON_AddNumberToObject(p,"move_y",(keys['w']||keys['W'])-(keys['s']||keys['S'])) && viewInput(&view,false,p);
    cJSON_Delete(p);
    if(!ok) { view.failed = true; glutLeaveMainLoop(); return; }
    glutPostRedisplay(); glutTimerFunc(50,timer,0);
}
int main(int argc,char **argv)
{
    if(!viewOpen(&view)) { fprintf(stderr,"Invalid init_view\n"); _Exit(1); }
    char name[44] = "player_";
    for(int i=0;i<36;i++) name[7+i] = view.playerId[i]=='-'?'_':view.playerId[i];
    name[43] = '\0'; ownHash = yahHashString(name);
    glutInit(&argc,argv); glutInitDisplayMode(GLUT_DOUBLE|GLUT_RGB); glutInitWindowSize(720,720);
    glutSetOption(GLUT_ACTION_ON_WINDOW_CLOSE,GLUT_ACTION_GLUTMAINLOOP_RETURNS);
    glutCreateWindow("YAH C02 - WASD / Esc"); glClearColor(0.08f,0.09f,0.12f,1.0f);
    glutDisplayFunc(display); glutReshapeFunc(reshape); glutKeyboardFunc(down); glutKeyboardUpFunc(up); glutCloseFunc(closeWindow);
    if(!viewReady(&view)) { viewClose(&view); _Exit(2); }
    glutTimerFunc(50,timer,0); glutMainLoop();
    _Exit(viewClose(&view)?0:3);
}
