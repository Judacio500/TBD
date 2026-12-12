#include "view_adapter.h"
#include "async.h"
#include "json_utils.h"
#include <math.h>
#include <float.h>
#include <stdlib.h>
#include <string.h>

static const cJSON *field(const cJSON *node, const char *name)
{
    return cJSON_GetObjectItemCaseSensitive(node, name);
}
static bool decode(const cJSON *node, unsigned depth, bool keyed, YAH_VALUE *out)
{
    const char *type;
    uint32_t ignored;
    *out = (YAH_VALUE){0};
    if(depth > 64 || !cJSON_IsObject(node) || !jsonGetString(node, "type", &type) ||
       (keyed ? !jsonGetU32(node, "key", &ignored) : field(node, "key") != NULL)) return false;
    const cJSON *v = field(node, "value");
    if(!strcmp(type, "nil")) return cJSON_IsNull(v);
    if(!strcmp(type, "int"))
    {
        int n;
        if(!jsonGetInt(node, "value", &n)) return false;
        *out = yahValueFromInt(n);
        return true;
    }
    if(!strcmp(type, "hash"))
    {
        uint32_t n;
        if(!jsonGetU32(node, "value", &n)) return false;
        *out = yahValueFromHash(n);
        return true;
    }
    if(!strcmp(type, "float"))
    {
        if(!cJSON_IsNumber(v) || !isfinite(v->valuedouble) || fabs(v->valuedouble) > FLT_MAX) return false;
        *out = yahValueFromFloat((float)v->valuedouble);
        return true;
    }
    if(!strcmp(type, "vec4"))
    {
        if(!cJSON_IsArray(v) || cJSON_GetArraySize(v) != 4) return false;
        float vec[4];
        for(int i=0; i<4; i++)
        {
            const cJSON *part = cJSON_GetArrayItem(v,i);
            if(!cJSON_IsNumber(part) || !isfinite(part->valuedouble) || fabs(part->valuedouble) > FLT_MAX) return false;
            vec[i] = (float)part->valuedouble;
        }
        *out = yahValueFromVec4(vec);
        return true;
    }
    if(!cJSON_IsArray(v)) return false;
    int n = cJSON_GetArraySize(v);
    if(!strcmp(type, "array"))
    {
        YAH_VALUE *items = n ? calloc((size_t)n, sizeof(*items)) : NULL;
        if(n && !items) return false;
        *out = yahValueFromArray(items,n);
        int i = 0;
        const cJSON *child;
        cJSON_ArrayForEach(child,v)
        {
            if(!decode(child,depth+1,false,&items[i++])) { yahFreeValue(out); return false; }
        }
        return true;
    }
    if(!strcmp(type, "dict"))
    {
        YAH_DICT *dict = yahCreateDict(n);
        if(!dict) return false;
        const cJSON *child;
        cJSON_ArrayForEach(child,v)
        {
            uint32_t key;
            YAH_VALUE value;
            if(!jsonGetU32(child,"key",&key) || yahDictHas(dict,key) || !decode(child,depth+1,true,&value))
            { yahFreeDict(dict); return false; }
            if(yahDictSet(dict,key,value)) { yahFreeValue(&value); yahFreeDict(dict); return false; }
        }
        *out = yahValueFromDict(dict);
        return true;
    }
    return false;
}
static bool snapshot(VIEW *view, const cJSON *p)
{
    const char *room;
    uint64_t seq,tick;
    if(!p || !jsonGetString(p,"room_id",&room) || !jsonIsUuid(room) ||
       !jsonGetSeq(p,"seq",&seq) || !jsonGetSeq(p,"tick",&tick) ||
       (view->roomId[0] && strcmp(room,view->roomId))) return false;
    if(view->world && seq <= view->seq) return true;
    if(view->world && tick < view->tick) return false;
    YAH_VALUE value;
    if(!decode(field(p,"world"),1,false,&value)) return false;
    if(value.type != YAH_TYPE_DICT) { yahFreeValue(&value); return false; }
    yahFreeDict(view->world);
    view->world = value.data.dict;
    memcpy(view->roomId,room,37);
    view->seq = seq;
    view->tick = tick;
    return true;
}
static bool validId(const char *id)
{
    size_t n = strlen(id);
    if(!n || n > 64) return false;
    for(size_t i=0;i<n;i++) if((unsigned char)id[i] < 32 || (unsigned char)id[i] > 126) return false;
    return true;
}
static bool envelope(const cJSON *root, const char **type, const cJSON **payload)
{
    int version;
    return root && jsonGetInt(root,"version",&version) && version == 1 &&
        jsonGetString(root,"type",type) && (*payload = jsonGetObject(root,"payload")) != NULL;
}
/* Only this function sends output. async.c owns serialization/flush. */
static bool send(const char *type, const char *id, const cJSON *payload, bool replaceable)
{
    cJSON *m = cJSON_CreateObject();
    cJSON *p = payload ? cJSON_Duplicate(payload,1) : cJSON_CreateObject();
    if(!m || !p || !cJSON_AddNumberToObject(m,"version",1) || !cJSON_AddStringToObject(m,"type",type) ||
       (id && !cJSON_AddStringToObject(m,"id",id)) || !cJSON_AddItemToObject(m,"payload",p))
    { cJSON_Delete(p); cJSON_Delete(m); return false; }
    char *line = cJSON_PrintUnformatted(m);
    cJSON_Delete(m);
    if(!line) return false;
    bool ok = asyncSend(line,replaceable) == IPC_OK;
    cJSON_free(line);
    return ok;
}
bool viewOpen(VIEW *view)
{
    if(!view) return false;
    *view = (VIEW){0};
    char *line = malloc(IPC_MAX_LINE+1u);
    if(!line) return false;
    cJSON *root = ipcInit() && ipcReceive(line) == IPC_OK ? jsonParseObject(line) : NULL;
    free(line);
    const cJSON *p;
    const char *type,*id,*game,*player,*version;
    bool ok = envelope(root,&type,&p) && !strcmp(type,"init_view") &&
        jsonGetString(root,"id",&id) && validId(id) &&
        jsonGetString(p,"game_id",&game) && jsonIsUuid(game) &&
        jsonGetString(p,"player_id",&player) && jsonIsUuid(player) &&
        jsonGetString(p,"game_version",&version) && *version && snapshot(view,jsonGetObject(p,"snapshot"));
    if(ok)
    {
        view->gameVersion = malloc(strlen(version)+1);
        ok = view->gameVersion != NULL;
        if(ok)
        {
            strcpy(view->gameVersion,version);
            strcpy(view->requestId,id);
            memcpy(view->gameId,game,37);
            memcpy(view->playerId,player,37);
        }
    }
    cJSON_Delete(root);
    if(!ok) { yahFreeDict(view->world); view->world = NULL; view->failed = true; }
    return ok;
}
bool viewReady(VIEW *view)
{
    if(!view || view->failed || view->ready || !view->world) return false;
    if(!asyncStart() || !send("view_ready",view->requestId,NULL,false)) { view->failed = true; return false; }
    view->requestId[0] = 0;
    view->ready = true;
    return true;
}
bool viewPoll(VIEW *view, VIEW_EVENT event, void *user)
{
    if(!view || !view->ready || view->failed || view->stopping) return false;
    for(int i=0;i<64;i++)
    {
        IPC_STATUS status;
        char *line;
        if(!asyncReceive(&status,&line)) break;
        cJSON *root = status == IPC_OK ? jsonParseObject(line) : NULL;
        free(line);
        const char *type,*id;
        const cJSON *p;
        bool ok = envelope(root,&type,&p);
        if(ok)
        {
            if(!strcmp(type,"shutdown"))
            {
                ok = jsonGetString(root,"id",&id) && validId(id) && !p->child;
                if(ok) { strcpy(view->requestId,id); view->stopping = true; }
            }
            else if(field(root,"id")) ok = false;
            else if(!strcmp(type,"snapshot")) ok = snapshot(view,p);
            else if(!strcmp(type,"game_event") || !strcmp(type,"game_over")) { if(event) event(type,p,user); }
            else ok = false;
        }
        cJSON_Delete(root);
        if(!ok) { view->failed = true; return false; }
        if(view->stopping) return false;
    }
    if(!asyncHealthy()) view->failed = true;
    return !view->failed;
}
bool viewInput(VIEW *view, bool reliable, const cJSON *controls)
{
    if(!view || !view->ready || view->stopping || view->failed || !cJSON_IsObject(controls)) return false;
    cJSON *p = cJSON_CreateObject();
    cJSON *copy = cJSON_Duplicate(controls,1);
    if(!p || !copy || !cJSON_AddStringToObject(p,"mode",reliable?"event":"state") || !cJSON_AddItemToObject(p,"controls",copy))
    { cJSON_Delete(copy); cJSON_Delete(p); view->failed = true; return false; }
    bool ok = send("input",NULL,p,!reliable);
    cJSON_Delete(p);
    if(!ok) view->failed = true;
    return ok;
}
bool viewClose(VIEW *view)
{
    if(!view) return false;
    bool ok = !view->failed && view->ready;
    if(ok) ok = send(view->stopping?"bye":"view_exit",view->stopping?view->requestId:NULL,NULL,false) && asyncDrain();
    yahFreeDict(view->world);
    free(view->gameVersion);
    view->world = NULL;
    view->gameVersion = NULL;
    view->ready = false;
    return ok;
}
const YAH_DICT *viewWorld(const VIEW *view) { return view ? view->world : NULL; }
