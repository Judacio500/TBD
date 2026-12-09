#include "yah_actions.h"
#include <math.h>
static void moveAxis(YAH_DICT *entity, uint32_t position, uint32_t velocity, float dt)
{
    float p, v;
    if (yahDictReadFloat(entity, position, &p) && yahDictReadFloat(entity, velocity, &v))
    {
        yahDictSetFloat(entity, position, p + v * dt);
    }
}
void yahActionMove2D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    static _Thread_local uint32_t xHash, yHash, vxHash, vyHash;
    if (!xHash)
    {
        xHash = yahHashString("x");
        yHash = yahHashString("y");
        vxHash = yahHashString("vx");
        vyHash = yahHashString("vy");
    }
    moveAxis(writeEntity, xHash, vxHash, dt);
    moveAxis(writeEntity, yHash, vyHash, dt);
}
void yahActionMove3D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    static _Thread_local uint32_t zHash, vzHash;
    if (!zHash)
    {
        zHash = yahHashString("z");
        vzHash = yahHashString("vz");
    }
    yahActionMove2D(readWorld, writeEntity, dt);
    moveAxis(writeEntity, zHash, vzHash, dt);
}
void yahActionAccelerate2D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    static _Thread_local uint32_t vxHash, vyHash, axHash, ayHash;
    if (!vxHash)
    {
        vxHash = yahHashString("vx");
        vyHash = yahHashString("vy");
        axHash = yahHashString("ax");
        ayHash = yahHashString("ay");
    }
    moveAxis(writeEntity, vxHash, axHash, dt);
    moveAxis(writeEntity, vyHash, ayHash, dt);
}
void yahActionAccelerate3D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    static _Thread_local uint32_t vzHash, azHash;
    if (!vzHash)
    {
        vzHash = yahHashString("vz");
        azHash = yahHashString("az");
    }
    yahActionAccelerate2D(readWorld, writeEntity, dt);
    moveAxis(writeEntity, vzHash, azHash, dt);
}
void yahActionRotate(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    static _Thread_local uint32_t angleHash, speedHash;
    if (!angleHash)
    {
        angleHash = yahHashString("angle");
        speedHash = yahHashString("rot_speed");
    }
    float angle, speed;
    if (yahDictReadFloat(writeEntity, angleHash, &angle) && yahDictReadFloat(writeEntity, speedHash, &speed))
    {
        angle = fmodf(angle + speed * dt, 360.0f);
        yahDictSetFloat(writeEntity, angleHash, angle < 0 ? angle + 360.0f : angle);
    }
}
void yahActionRotate3D(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    static _Thread_local uint32_t angles[3], speeds[3];
    if (!angles[0])
    {
        angles[0] = yahHashString("pitch");
        angles[1] = yahHashString("yaw");
        angles[2] = yahHashString("roll");
        speeds[0] = yahHashString("pitch_speed");
        speeds[1] = yahHashString("yaw_speed");
        speeds[2] = yahHashString("roll_speed");
    }
    for (int i = 0; i < 3; i++)
    {
        float angle, speed;
        if (yahDictReadFloat(writeEntity, angles[i], &angle) && yahDictReadFloat(writeEntity, speeds[i], &speed))
        {
            angle = fmodf(angle + speed * dt, 360.0f);
            yahDictSetFloat(writeEntity, angles[i], angle < 0 ? angle + 360.0f : angle);
        }
    }
}
void yahActionFadeColor(YAH_DICT *readWorld, YAH_DICT *writeEntity, float dt)
{
    (void)readWorld;
    static _Thread_local uint32_t colorHash, fadeSpeedHash;
    if (!colorHash)
    {
        colorHash = yahHashString("color");
        fadeSpeedHash = yahHashString("fade_speed");
    }
    float *color = yahDictGetVec4(writeEntity, colorHash), speed;
    if (color && yahDictReadFloat(writeEntity, fadeSpeedHash, &speed))
    {
        color[3] -= speed * dt;
        if (color[3] <= 0.0f)
        {
            color[3] = 1.0f;
        }
    }
}
int yahRegisterActions(YAH_VTABLE *vt)
{
    return yahVTableRegister(vt, "move_2d", yahActionMove2D) ||
        yahVTableRegister(vt, "move_3d", yahActionMove3D) ||
        yahVTableRegister(vt, "accelerate_2d", yahActionAccelerate2D) ||
        yahVTableRegister(vt, "accelerate_3d", yahActionAccelerate3D) ||
        yahVTableRegister(vt, "rotate", yahActionRotate) ||
        yahVTableRegister(vt, "rotate_3d", yahActionRotate3D) ||
        yahVTableRegister(vt, "fade_color", yahActionFadeColor) ? -1 : 0;
}
void yahRegisterBaseActions(YAH_VTABLE *vt)
{
    yahRegisterActions(vt);
}
