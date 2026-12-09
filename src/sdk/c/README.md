# YAH SDK — C Foundation (C01)

This is the first production-oriented C increment, not a finished SDK. It implements the transport and JSON infrastructure while leaving the runtime initialization, fixed step and protocol dispatch as guided student tasks. No changes to YAHAIRA, Java, server code or databases are included.

## Setup (MSYS2 MINGW64)

Use the MINGW64 shell, not the MSYS or UCRT64 shell. Install the build tools and cJSON if missing:

```bash
pacman -S --needed make mingw-w64-x86_64-gcc mingw-w64-x86_64-pkgconf mingw-w64-x86_64-cjson
```

cJSON is an external dependency (not vendored). The Makefile uses `pkg-config --cflags --libs libcjson`. If necessary, check `pkg-config --modversion libcjson`. The executable requires cJSON's runtime library to be discoverable on PATH in Windows (normally `C:/msys64/mingw64/bin`).

Extract the unchanged `YAHAIRA-MVP-fixed.zip` into `src/engine/YAHAIRA/` at the repository root. The archive's `src/yah.h` must end up at `src/engine/YAHAIRA/src/yah.h`; do not add an extra nested directory.

Extract this archive at the repository root on `main`. Its files are under `src/sdk/c/` only. From there:

```bash
cd src/sdk/c
make
make check
./build/yah-sdk.exe < examples/smoke.ndjson
```

On Linux use `build/yah-sdk` (no `.exe`) and install `gcc`, `make`, `pkg-config` and `libcjson-dev` for Debian/Ubuntu, or equivalent. Override `ENGINE` if your engine is elsewhere.

The smoke example sends two unknown operations and one invalid envelope. Expect `UNKNOWN_TYPE`, `INVALID_PAYLOAD`, `UNKNOWN_TYPE` on stdout, one JSON object per line, then exit code 0. Diagnostics appear on stderr. This deliberately demonstrates recoverable application errors before handlers are implemented.

## File responsibilities

| File | Role | Ownership |
|---|---|---|
| `ipc.h/.c` | Bounded UTF-8 NDJSON framing, read/write/flush | Provided |
| `json_utils.h/.c` | JSON validation, typed getters and exact source spans | Provided |
| `protocol.h/.c` | Envelope decoding, replies, initialization arguments, dispatcher | Shared; implement TODO 6 |
| `runtime.h/.c` | YAHAIRA lifecycle, one fixed step, counters | Shared; implement TODO 1–5 |
| `main.c` | Synchronous read/decode/dispatch/cleanup loop | Provided for this increment |
| `tests/test_foundation.c` | Checks provided helpers and engine parser linkage | Provided |
| `examples/init.ndjson` | Valid C01 initialization request with `move_2d` | Provided |

## First coding block

Work in `src/runtime.c` first. Read the numbered conceptual notes and TODOs. Use the signatures in `runtime.h` and the exact public engine API below. The helper `runtimeDestroy()` is already implemented so you can focus on the successful path and failure ownership.

```c
YAH_DICT *yahParseJsonString(const char *jsonString);
YAH_VTABLE *yahCreateVTable(int capacity);
int yahRegisterActions(YAH_VTABLE *vt); // 0 on success
YAH_GAME_LOOP *yahCreateGameLoop(YAH_DICT *initialWorld, YAH_VTABLE *vt, float targetFPS);
void yahGameLoopTick(YAH_GAME_LOOP *loop, float realDeltaTime);
YAH_DICT *yahWorldGetEntity(YAH_DICT *world, const char *entityName);
float *yahDictGetFloat(YAH_DICT *dict, uint32_t keyHash);
uint32_t yahHashString(const char *str);
void yahFreeDict(YAH_DICT *dict);
void yahFreeVTable(YAH_VTABLE *vt);
void yahFreeGameLoop(YAH_GAME_LOOP *loop);
```

`yahCreateGameLoop` takes ownership of the initial world only on success; it borrows the VTable. `runtimeStep` should call the engine with its own `fixedDeltaTime` and inspect `lastError`. In the initial test the accumulator begins at zero. No other thread may touch the loop. Current-world pointers are borrowed only until the next tick. `yahGameLoopSnapshot` will return an owned deep copy in the serialization increment.

Next implement `protocolDispatch` (TODO 6) in `src/protocol.c`, following the notes. `protocolReadInit` returns borrowed room ID and a separately allocated scene string; free the scene after `runtimeStart`. `protocolSend` consumes the passed cJSON payload even if sending fails. `protocolError` wraps application errors; `IPC_STATUS` means transport status, not the operation outcome.

For the first native smoke of your work, log successful initialization to stderr and check the runtime in a debugger or temporary native test. Do not emit a fake `ready`: C01 requires a typed snapshot in `ready`. The next increment adds the serializer and that reply, followed by the asynchronous runtime and Java communicator.

## Contract alignment and outstanding work

- NDJSON: UTF-8, LF, CRLF accepted, up to 1 MiB excluding delimiter. EOF with an unfinished frame is rejected. Only protocol frames on stdout. Invalid complete frames are drained; unsupported versions terminate the process.
- Envelope: version 1, type, payload object and a correlation ID for known request/reply operations. If a malformed frame has no trustworthy ID, an error has no ID. Unknown operations are currently rejected, including init/shutdown until the dispatcher TODO is filled.
- Scene extraction preserves original numeric spelling, including `0.0` vs `0` and exponent notation. This is necessary for the engine parser. Do not reconstruct the initial scene with `cJSON_PrintUnformatted`.
- JSON helpers enforce strict syntax, valid UTF-8, finite parsed numbers, no duplicate decoded keys, no NUL (including escaped NUL), and a syntactic depth cap of 256. This is separate from the typed snapshot depth limit of 64. Integral getters use cJSON's double representation; full lexical integer/range validation for untrusted network messages, exact semver validation, scene identifier/hash collision checks and game-specific validation remain future integration tasks. This scaffold assumes a trusted local Java parent, not direct network input.
- Pending: serializer, `ready`/snapshots, join/leave/input semantics, game-specific hooks, simulation clock, bounded reader/writer queues and timeout policy. No concurrent C behavior yet. Do not treat this increment as complete C01 compliance.

## Verification and authorship

Foundation generated with AI assistance. The student implements the numbered TODOs and subsequent components. Native checks and process smoke checks were run in Linux with GCC, the actual frozen engine sources and the installed cJSON 1.7.18 shared library (using a temporary local API declaration header because the development package was unavailable). The archive uses the normal upstream cJSON header and pkg-config, not that temporary header. The Windows build and dependency installation have not been tested here. No actual YAHAIRA runtime loop or Java integration has been validated by this increment.
