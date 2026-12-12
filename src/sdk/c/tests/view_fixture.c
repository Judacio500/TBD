#include "view_adapter.h"
#include "async.h"
#include "api/core/yah_hash.h"
#include <stdio.h>
#include <stdlib.h>
static bool eventSeen;
static void onEvent(const char *type, const cJSON *payload, void *unused)
{
    (void)type; (void)payload; (void)unused;
    eventSeen = true;
}
int main(void)
{
    VIEW view;
    if(!viewOpen(&view) || !viewReady(&view)) _Exit(1);
    cJSON *controls = cJSON_CreateObject();
    cJSON_AddNumberToObject(controls,"move_x",1);
    cJSON_AddNumberToObject(controls,"move_y",0);
    if(!viewInput(&view,true,controls) || !viewInput(&view,false,controls)) _Exit(2);
    cJSON_Delete(controls);
    bool reported = false;
    while(viewPoll(&view,onEvent,NULL))
    {
        if(!reported && view.seq >= 2 && eventSeen)
        {
            float x;
            if(!yahDictReadFloat(view.world,yahHashString("x"),&x) || x != 2.0f) _Exit(3);
            fprintf(stderr,"VIEW_FIXTURE_OK\n");
            reported = true;
        }
        sdkSleepMs(2);
    }
    _Exit(viewClose(&view) ? 0 : 4);
}
