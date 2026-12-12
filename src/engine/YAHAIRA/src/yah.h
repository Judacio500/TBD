#ifndef YAH_H
#define YAH_H
/* Init -> Queue -> Tick -> Render (optional) -> Shutdown.
 * On successful yahCreateGameLoop, the loop owns both worlds; vtable is borrowed.
 * Queue/tick/snapshot/shutdown require external serialization per room.
 * Current-world pointers are borrowed only until the next tick.
 * Renderer functions require a current compatibility-profile OpenGL context.
 */
#ifdef __cplusplus
extern "C" {
#endif
#include "api/core/yah_hash.h"
#include "api/core/yah_types.h"
#include "api/io/yah_json.h"
#include "api/ecs/yah_vtable.h"
#include "api/gameloop/gameloop.h"
#include "api/actions/yah_actions.h"
#include "api/physics/yah_physics.h"
#include "api/game/yah_game.h"
#include "graphics/renderer/yah_renderer_gl.h"
#ifdef __cplusplus
}
#endif
#endif
