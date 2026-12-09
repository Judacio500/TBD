# C SDK — asynchronous integration

## Build and run

From `src/sdk/c` (MSYS2 MINGW64 or Git Bash with MinGW64 on PATH):

```sh
mingw32-make && mingw32-make check
python tests/test_async.py build/yah-sdk.exe
```

Linux: `make && make check`, then `python3 tests/test_async.py build/yah-sdk`.
MinGW needs the winpthreads runtime and headers (`mingw-w64-x86_64-winpthreads`); GCC must use the same toolchain as cJSON. Keep the corresponding runtime DLLs accessible when Java starts the executable. No changes to the engine or runtime.c are required.

## Read in this order

1. `main.c`: `main()` -> `receiveCommands()` -> `dispatchFrame()` -> `protocolDispatch()`. Main is the only engine owner. Its clock does not wait for input. A join/leave may consume the scheduled step; the owner then skips its usual step.
2. `async.c`: `reader()` -> `push()` -> `asyncReceive()`. The reader moves owned NDJSON strings, not engine objects. `protocolSend()` -> `asyncSend()` -> `writer()` -> `ipcSend()`. The writer flushes stdout; the owner never blocks on pipe writes. Both queues are limited to 1024 frames and 16 MiB of queued text each; one pending snapshot is replaceable. Reliable queue overflow is fatal, never silently dropped. A reliable response discards the pending older snapshot. An in-flight frame is always completed before a newer one. A 5-second frame-level output progress deadline isolates blocked children.
3. `game_adapter.c`: `gameInput()` validates controls and stores the newest state for each joined player. `gameStep()` maps controls to queued engine velocity changes, then calls `runtimeStep()`. `gameJoin()`/`gameLeave()` queue spawn/destroy and confirm only after an engine step. `main.c:publish()` increments seq and emits spontaneous snapshots. A phase accumulator supports non-divisible rates (e.g. 60/25).

## Demo policy, not final game semantics

The movement demo expects a `player` entity in the initial scene with float `x`, `y` and the built-in `move_2d` action. Before the first join, the example player moves according to the scene. On first join the adapter captures the current template, removes the original entity and clones the template for each joined player. Each generated name is `player_` plus the canonical UUID with hyphens replaced by underscores; the public entity key is its FNV-1a hash. Existing entity hash collisions are rejected. Up to 16 joined demo players, with server-side catalog limits to be enforced in Java. Each player gets velocity `2 * move_x`, `2 * move_y` (each input in [-1,1]); after 500 ms without a newer valid state, controls are neutralized. `input_seq` may start at zero; duplicate/out-of-order state inputs are ignored. Discrete events are explicitly rejected until the real game's adapter defines them. No game-over or game events generated yet. Snapshots currently contain the complete demo world, not a game-specific public projection. Players are represented by hashed names, not extra UUID fields in engine dictionaries.

## Shutdown and limitations

The workers are process-scoped. A blocking stdin reader is intentionally not joined: after freeing the engine and draining queued output, `_Exit` lets the OS release worker/queue resources. Java must still separately drain stdout/stderr and enforce its own init and shutdown deadlines. EOF during a live simulation is a failure. Under long scheduler delays, catch-up is bounded and excess wall-clock lag is discarded without fabricating completed ticks. The clock uses QueryPerformanceCounter on Windows and CLOCK_MONOTONIC on Linux; the 1 ms polling sleep is not a real-time scheduling guarantee. Output stall is measured by completed frames, not individual bytes. This is a headless demo adapter, not the graphical C02 adapter.

AI-assisted infrastructure and demo adapter; the student's runtime.c is preserved. This patch replaces main.c, protocol.c and Makefile. The dispatcher retains init/ready and shutdown/bye and adds join/leave/input.
