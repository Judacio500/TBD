# YAH Java SDK — C01 headless room endpoint

This module provides one `RoomEngine` per authoritative C process. It deliberately contains no sockets, database access, authentication, room directory, game-specific controls or C02 graphical endpoint.

## Build and test (JDK 21, Maven, existing C SDK)

From the repository root, in Git Bash with the MSYS2 MINGW64 toolchain on PATH:

```bash
(cd src/sdk/c && mingw32-make && mingw32-make check && mingw32-make check-async && mingw32-make check-game)
mvn -pl src/sdk/java -am test
```

On Linux use `make` in place of `mingw32-make`. The C build must produce `yah-sdk` (demo) and `yah-fixture` (3D fixture), with `.exe` on Windows. The server module already depends on `yah-sdk-java` in the platform skeleton. Use `mvn -pl src/server -am package` after creating the server. Maven resolves Jackson and JUnit dependencies. Do not skip integration tests when validating this delivery.

## Server integration

```java
import io.github.judacio500.yahplatform.sdk.*;
import java.nio.file.Path;
import java.util.UUID;

// Replace these values with trusted catalog/world data from the server.
var config = new RoomConfig(UUID.randomUUID(), UUID.randomUUID(), "1.0.0",
    UUID.randomUUID(), 60, 20, JsonSupport.parseObject("""
    {"player":{"x":0.0,"y":0.0,"vx":2.0,"vy":0.0,"action":"move_2d"}}
    """));
var room = RoomEngine.start(Path.of("src/sdk/c/build/yah-sdk.exe"), config,
    new RoomListener()
    {
        @Override
        public void onSnapshot(Snapshot snapshot)
        {
            // Hand off to the server's bounded network publication queue.
        }
    });
// Identity comes from authenticated session, never from untrusted controls.
UUID playerId = UUID.randomUUID(); // Example only.
room.joinPlayer(playerId);
boolean queued = room.sendInput(playerId, 0, InputMode.STATE,
    JsonSupport.parseObject("{\"move_x\":1,\"move_y\":0}"));
// False means backpressure: replace/drop stale state or report rejected event.
Snapshot current = room.getLatestSnapshot();
// current.toJson() returns an independent typed snapshot for forwarding.
room.leavePlayer(playerId);
room.shutdown();
```

Use the explicit argv overload of `start` if the game has a different working directory or requires arguments. The executable and arguments must come from a trusted game registry, not client input. Keep one room instance per room UUID, not per connection. `start`, `joinPlayer`, `leavePlayer` and `shutdown` block their calling task; run them on room-management tasks, not a network receive loop. `sendInput` serializes a defensive copy and enqueues a frame without waiting for the game tick or a pipe write. `true` means queued, not applied; no automatic retries of mutations. Maintain monotonic input sequence numbers per player/mode according to the game contract.

Callbacks execute on a dedicated notification worker. They can arrive during `start`, before it returns, and should not block on network or database I/O. Intermediate snapshots may be replaced; reliable events are queued with bounded capacity, and overload fails the room instead of silently dropping events. `onError` reports uncorrelated nonfatal engine errors, `onFailure` reports terminal room failure. `getInitialSnapshot()` preserves tick zero; `getLatestSnapshot()` never moves backward by sequence. `Snapshot.toJson()` returns a copy; `Snapshot.world()` offers a read-only typed view (`get`, `contains`, `asFloat`, `asInt`, `asHash`, `asVec4`, `at`). No need to traverse it when forwarding. `getStderrTail()` is bounded diagnostic data, not client output.

## Source map

- `RoomEngine`: ProcessBuilder, NDJSON queues, writer/reader, correlation, cache, lifecycle, notification worker and watchdog.
- `RoomConfig`: initial scene and room metadata; preserves float lexical types for C.
- `Ndjson`, `JsonSupport`: bounded UTF-8 framing and JSON validation.
- `Snapshot`, `YahNode`: immutable typed world representation with FNV-1a lookup.
- `RoomListener`, `InputMode`, `EngineException`: public integration types.
- `CodecTest`, `RoomTransportTest`, `MockChild`, `RoomEngineTest`: codec, simulated child, real C integration and isolated room failure.

## Verification status

The JDK-only NDJSON framing smoke test passed (CRLF, incomplete EOF, NUL, malformed UTF-8, BOM, maximum frame length and write). Maven, Jackson and JUnit were unavailable in the delivery environment, so full Java compilation and JUnit execution against C remain unverified. The dependency versions are pinned; verify using the Maven command above. The room SDK is C01 only; C02 and the network/database layers are out of scope. Failure notification cannot guarantee delivery if the application's listener itself blocks indefinitely. An accepted event is not a guarantee that game rules will apply it. This module is an AI-assisted implementation for review and validation, not a production security audit.
