#ifndef YAH_TEST_GL_H
#define YAH_TEST_GL_H
#define near
#define far
#define GL_TRIANGLES 4u
#define GL_PROJECTION 0x1701
#define GL_MODELVIEW 0x1700
#define GL_QUADS 7u
#define GL_POLYGON 9u
#define GL_LINE_LOOP 2u
void glBegin(unsigned int mode);
void glEnd(void);
void glVertex2f(float x, float y);
void glPushMatrix(void);
void glPopMatrix(void);
void glTranslatef(float x, float y, float z);
void glRotatef(float angle, float x, float y, float z);
void glColor4f(float r, float g, float b, float a);
void glVertex3f(float x, float y, float z);
void glMatrixMode(unsigned int mode);
void glLoadIdentity(void);
void glOrtho(double l, double r, double b, double t, double n, double f);
void glFrustum(double l, double r, double b, double t, double n, double f);
#endif
