# Server implementation order

Read local ARCHITECTURE.md first. All business methods are intentional stubs, not a ready server.

1. CatalogService, SessionManager, AuthService; RoomManager and listener using DevelopmentData.
2. ServerMain wiring, public TCP, TLS control and lifecycle. Test two independent rooms.
3. UdpChannelRegistry, UdpDispatcher, UdpServer, SnapshotPublisher (state/sequence, HMAC, fallback).
4. MulticastPublisher. Diagnostic CLI and reusable receiver are a separate module/task.
5. Replace InMemoryRepositories using JDBC/Mongo adapters; integrate actual game packages.

Build from repository root: `mvn -pl src/server -am package -DskipTests`.
Foundation tests: `mvn -pl src/server -am test -Dtest=FoundationTest -Dsurefire.failIfNoSpecifiedTests=false`.
SDK tests: `mvn -pl src/sdk/java -am test`.

Never run development repositories in production. No change to C02 or common source.
