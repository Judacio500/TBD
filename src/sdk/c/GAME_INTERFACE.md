# Game boundary — C01 headless SDK

The SDK owns IPC, envelope validation, the fixed-step clock, the engine runtime,
serialization and reliable replies. A linked game owns mechanics, player
membership, input sequencing, action limits and the public world definition.
The game does not open sockets or write to stdout. No dynamic plugin loader is
required. One process represents one room.

## Build and test

From `src/sdk/c` in Git Bash (MinGW64 toolchain already installed):

```sh
mingw32-make && mingw32-make check && mingw32-make check-async && mingw32-make check-game
```

`build/yah-sdk.exe` remains the 2D demo executable for backward compatibility.
`build/yah-fixture.exe` is an independent 3D test fixture, not the actual game.
Both use the same SDK and engine. On Linux, omit `.exe` and use `make`.

To build a real game's adapter, implement the hooks in `include/game_adapter.h`
in a game-owned C source file and use a distinct output name, for example:

```sh
mingw32-make GAME=examples/my_game.c SDK_EXE=build/my-game.exe
```

`my_game.c` is an example path, not a file supplied in this patch. Multiple
sources can be provided as a quoted space-separated GAME value. Use a new
output path for each game (or clean before changing the selected sources).
The real game can register additional actions in `gameOnStart` on the existing
VTable. It must not own or free the SDK runtime, loop, VTable or live world.

## Follow the calls

- `protocolDispatch(init)` -> `runtimeStart` -> `gameOnStart` -> public snapshot -> `ready`.
- `protocolDispatch(player_join/leave)` -> SDK `gameJoin/gameLeave` ->
  game `gameOnJoin/gameOnLeave` -> one `gameStep` -> SDK acknowledgement.
- `protocolDispatch(input)` -> SDK `gameInput` -> game `gameOnInput`.
  The SDK validates UUID, sequence range, state/event mode and controls object.
  The game validates membership, replay/deduplication and the actual controls.
- `gameStep` -> `gameBeforeStep` -> `runtimeStep` -> `gameAfterStep`.
  The last hook can emit events at the completed tick.
- `serializerSnapshot` -> deep world clone -> `gameProjectWorld` -> typed JSON.
- `gameDestroy` -> `gameOnDestroy` (also when initialization failed or never ran)
  -> main releases the engine.

## Ownership and failure rules

All game hooks run on the simulation thread. IDs, JSON objects, runtime and
world references are borrowed; copy data if it must persist across a call.
Use the engine queue API for simulation mutations. `GAME_ACCEPT` permits a
reply/continued simulation, `GAME_REJECT` must not have mutated state or queued
commands, `GAME_FATAL` closes the room. A join/leave is acknowledged after the
queued changes have been applied by the engine. The SDK cannot infer whether a
game's hook implemented the intended rules.

`gameProjectWorld` may remove private fields from the SDK-owned deep copy
(`yahDictRemove` returns 1 on successful removal). It must neither free nor
retain the copy or change the live world. Return true with no edits only when
all fields are public. The projection applies to ready, player_joined and
periodic snapshots. It is a public view, not a server checkpoint.

`gameEmitEvent` accepts a game-supplied unique UUID, event name, owned cJSON
object and public flag. `gameEmitOver` accepts an owned array of objects with
player_id and int32 score. The SDK sets the tick, sends reliable frames and
allows only one successful final result per room. Both take ownership on
success or failure; propagate false as a fatal error. `game_over` does not
stop the clock by itself; Java controls process shutdown, and the game decides
what simulation may do after its result. Java validates result participants,
persists events, and forwards only public ones.

The 2D demo retains its original 16-slot cap and state input rules; the SDK
has neither that cap nor a dimension-specific control schema. The independent
3D fixture uses a single bound entity, a discrete movement event, a final
result and a private field. Neither fixture defines the actual game's rules.

## Remaining contract validation

This patch supplies the C01 message routes and game hooks, not formal full
contract certification. Game/version identity and semantic scene validation
(including identifier/hash collisions), adversarial stress tests, reliable
input replay policy for the real game, native Windows regression, Java SDK
integration and C02 remain to be validated. Do not treat fixture rules as a
production game policy. Existing `ASYNC.md` describes the previous demo layout;
this document supersedes its game adapter description.
