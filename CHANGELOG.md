# Changelog

All notable changes to JMQX are documented in this file. The English version is the primary one; the Chinese translation is in [CHANGELOG.zh-CN.md](CHANGELOG.zh-CN.md).

Each release section lists the upgrade notes first, followed by Security, Added, Changed, Fixed, Documentation and Removed.

## [Unreleased]

### Added

- **3rd-party MQTT 3.1.1 & 5.0 interoperability suites**: added `PahoMqttInteropTest` (Eclipse Paho MQTT v3 & v5 over TCP + WebSocket + RocksDB), `scripts/interop/mqttjs-interop.mjs` (Node.js MQTT.js 5.x over TCP + WebSocket), and `scripts/interop/mosquitto-interop.sh` (`mosquitto_pub` / `mosquitto_sub` CLI v3.1.1 & v5.0), all wired into CI (`build-and-test` and new `interop-and-containers` job).
- **Testcontainers real external integration tests**: added `ExternalProvidersTestcontainersTest` in `jmqx-plugin` (Testcontainers `1.21.4`, `@Testcontainers(disabledWithoutDocker = true)`) verifying `RedisAuthProvider`/`RedisAclAuthorizer` (`redis:7-alpine`), `JdbcAuthProvider`/`JdbcBatchedRuleSink` (`postgres:16-alpine`), and `KafkaBatchedRuleSink`/`KafkaMessageBridge` (`apache/kafka-native:3.8.0`). CI enforces that all 3 container tests execute and pass with zero skips.
- **Reproducible benchmark suite & public report**: enhanced `jmqx-bench` with `--durationSeconds`, `--measureLatency`, `--subscribeMode`, smooth 20 Hz publish pacing, `LatencyTracker` (`P50`/`P95`/`P99`/`Max`), and `JmqxBenchConfigAndLatencyTest`; added one-command runner `scripts/bench/run-reproducible-bench.sh` and published hardware-documented results and interop matrix in `docs/BENCHMARKS.md`.
- **Compacted Raft snapshots & log compaction**: implemented deterministic `CompactedMetadataState` (all 10 metadata namespaces + bounded LRU for `session.client` `online` markers, excluding ephemeral `kick`/`auth_cache_evict`) and atomic CRC32-verified `MetadataSnapshotCodec` (`jmqx-metadata-snapshot.bin`, length-prefixed UTF-8 with no 64 KB `writeUTF` limit). Wired real `onSnapshotSave`/`onSnapshotLoad` (with compensating deletes for stale entries on `InstallSnapshot`) into both `SofaJraftConsensusEngine` and `SofaJraftMetadataCommandGateway`, enabled `snapshotIntervalSecs: 1800` by default, exposed `jmqx_cluster_raft_snapshot_*` Prometheus gauges, and added `CompactedMetadataStateAndCodecTest` and `SofaJraftSnapshotAndChaosTest`.
- **Crash-recovery & Raft failover tests**: added `BrokerRestartRecoveryIntegrationTest` (lossless RocksDB restart recovery across QoS 1/2, Will, Retained, persistent sessions, and offline MQueue), `AsyncStoresAndDispatcherTest`, and `SofaJraftClusterFailoverTest` (real 3-node leader election, replication, leader crash failover, and log replay on restart).
- **Expanded test coverage & CI gates**: added `BrokerPropertiesTest`, `RocksDbAdminStateStoreAndCodecTest`, `BuiltInDatabaseUserServiceTest`, `JmqxMetadataProjectionHandlersTest`, and `AdminApiV1EndToEndTest` (221 tests passing; total JaCoCo line coverage raised from 54.6% to 65.7%); added `.github/workflows/bench.yml` (scheduled/manual JMH regression workflow) and a 60% total line coverage floor gate in `ci.yml`.

### Fixed

- Accept zero-length `ClientId` with `cleanSession=true` in MQTT 3.1.1 per §3.1.3.1 by assigning a unique server ClientId (`jmqx-<uuid>`), fixing default `mosquitto_pub`/`mosquitto_sub -V 311` connections without `-i`; zero-length `ClientId` with `cleanSession=false` continues to be rejected with `IDENTIFIER_REJECTED`.
- Omit the default `RECEIVE_MAXIMUM` (`65535`) property from MQTT 5.0 `CONNACK` per MQTT 5.0 §3.2.2.3.3 (where absent defaults to `65535`). This avoids an Eclipse Paho MQTT v5 1.2.5 interoperability defect where property `0x21` is decoded as a signed short (`-1`), rejecting every publish with `MqttException(32202)`.
- `RocksDbAdminStateStore.replayPersistedState()` now replays `cluster-summary:` entries before `cluster-config:` entries so persisted cluster display names and seed core nodes are preserved across restarts instead of being shadowed by placeholder summaries.

## [1.2.0] - 2027-01-02

This release delivers a zero-dependency SPI extension framework with a standalone example project, an official production Helm chart published as a GHCR OCI artifact, OpenAPI 3.0.3 contract specs, JMH hot-path microbenchmarks, Docker Compose stacks, major core refactoring, and comprehensive CI/CD quality gates.

### Added

- **SPI extensibility (`jmqx-spi`)**: zero-runtime-dependency Java 25 contracts discovered via `ServiceLoader` for `BrokerLifecycleHook` (with zero-allocation fast path when no hooks are registered and per-hook exception isolation), `MessageBridgePlugin`, and `RuleSinkPlugin` (wrapped in bounded async micro-batch `SpiRuleSinkAdapter`).
- **Standalone SPI example (`examples/spi-plugin-demo`)**: runnable demo implementing `AuditLifecycleHook` and `ConsoleAlertRuleSinkPlugin` with `META-INF/services/` descriptors, unit tests, and CI verification.
- **Official Helm Chart (`deploy/helm/jmqx`)**: production-ready Kubernetes chart with Core StatefulSet, Replicant Deployment, Headless/MQTT/Admin Services, optional Secret/HPA/PDB/ServiceMonitor, `fsGroup: 1000`, `RuntimeDefault` seccomp, ZGC + Compact Object Headers, and `preStop` draining; published to `oci://ghcr.io/lcwseven/charts/jmqx` by the release workflow.
- **JMH microbenchmarks (`jmqx-bench`)**: `BrokerHotPathBenchmark` covering `TopicMatcher`, `LocalSubscriptionRegistry`, and `CompiledRuleSql` evaluation.
- **OpenAPI 3.0.3 specification (`docs/openapi.yaml`)**: documents health probes, auth, and all `/api/v2/*` endpoints, verified by `OpenApiSpecContractTest`.
- **Docker Compose & community tooling**: root `docker-compose.yml` (+ `--profile monitoring` Prometheus/Grafana), `deploy/docker/docker-compose.cluster.yml` (3 Core + 1 Replicant), Maven Wrapper (`./mvnw`), `.editorconfig`, `docs/CODE_STYLE.md`, Spotless (`3.12.0`), Checkstyle, JaCoCo (`0.8.14`), CodeQL, Dependabot, `CONTRIBUTING.md`, `SECURITY.md`, `CODE_OF_CONDUCT.md`, and issue/PR templates.
- **Multi-arch container publishing**: release workflow pushes `linux/amd64` and `linux/arm64` images to `ghcr.io/lcwseven/jmqx`.

### Changed

- **Modular decomposition**: broke down `MqttBrokerMessageHandler` (2,799 -> 455 lines), `AdminPanelServer` (2,235 -> 717 lines), and `JmqxApplication` (2,507 -> 508 lines) into focused, unit-tested components.
- **Test coverage**: expanded suite to 209 passing tests with JaCoCo line coverage at 54.6% (including `NettyMqttTransportTest`, `HttpAuthAndAclProviderTest`, `MessageBridgePipelineTest`, and SPI integration tests).

### Fixed

- Eliminated flaky timing in `RuleEngineTest.shouldIsolateSlowSinkAndRenderRepublishTemplateWithoutBlockingCaller` using deterministic `CountDownLatch` synchronization.

### Documentation

- Added `docs/SPI_GUIDE.md`, `docs/CODE_STYLE.md`, `jmqx-bench/README.md`, and `examples/spi-plugin-demo/README.md`, and synchronized READMEs and the official documentation portal for `v1.2.0`.

## [1.1.0] - 2027-01-02

This release focuses on protocol conformance, reliability and admin-plane security: it fixes a JVM crash on shutdown under traffic, sessions deleting each other's state during takeover and several MQTT 5 conformance gaps, and rebuilds console login around session tokens.

### Upgrade notes — read before upgrading from 1.0.0

- **Console password**: on first start, if no password is configured (or it is still the factory value `public`), a random password is generated, printed once in a WARN log entry and then persisted in the admin state store. To set a fixed password use `-Djmqx.admin.auth.password` (**only effective on first start**; for an existing data directory, change it in the console).
- **The console now binds to `127.0.0.1` by default** (previously `0.0.0.0`). The Docker image and the Kubernetes manifests set `0.0.0.0` explicitly; before exposing the console on other interfaces, change the password and enable `jmqx.admin.panel.tls.enabled`.
- **Console login now uses session tokens**: after logging in through the page the browser stores only a token (no longer the password), and changing the password invalidates every session. Scripts and node reporting can still use HTTP Basic.
- **Cross-site requests**: non-GET admin API requests must be same-origin and carry a JSON body; cross-site form submissions get 403.
- **The internal reporting API `/api/v1/internal/*` is no longer open to anonymous callers**: it requires admin credentials or the shared secret `jmqx.admin.panel.internalToken` (header `X-Jmqx-Internal-Token`). Node reporting calls it by default with the admin account configured on the node itself (HTTP Basic). If the admin password has been changed in the console, update the configuration on every node or switch to `internalToken`; otherwise reporting keeps receiving 401 and the failures count towards the login lockout (per source address).
- **`publish.noLocalEnabled` now defaults to `false`**: clients receive their own publications (standard MQTT behavior); the MQTT 5 No Local subscription option is unaffected. Set it to `true` explicitly if you rely on the old global suppression.
- **MQTT 3.1.1 `cleanSession=0` sessions expire after 7 days by default** (`jmqx.broker.session.persistentExpirySeconds`; `0` means never expire).
- **`$SYS/...` is no longer matched by `#` or `+`**; explicit filters such as `$SYS/#` are unaffected.
- **The Docker image runs as an unprivileged user (uid 1000)**: bind-mounted data directories must be writable by it (`chown -R 1000:1000`), and Kubernetes volumes need `fsGroup: 1000` (the bundled manifests set it).
- **The fat jar no longer ships RocksDB native libraries for musl (Alpine), ppc64le / s390x / riscv64 or 32-bit platforms**; its size drops from 146 MB to 87 MB.
- **Sample files in the repository root**: `auth-users.txt` was deleted; `acl-rules.txt` is now a template without active rules (the `allow * * #` line at the end of the old file allowed everything once the file ACL was enabled).
- **Passwords in external auth tables**: JDBC / Redis authentication accepts `pbkdf2-sha256$<iterations>$<salt>$<hex>`, salted sha256 / sha512 / sha1 and bcrypt formats; plaintext is still supported (now compared in constant time).
- **Cluster**: Raft snapshots are disabled by default and refused by the engine (state is rebuilt by replaying the log; the previous empty snapshots truncated the log and lost metadata); `jmqx.cluster.raft.snapshotIntervalSecs` defaults to `0`.

### Security

- Console login is now session-based: `POST /api/v1/admin/login` exchanges a username and password for a random token (the browser keeps only the token in sessionStorage, never the password), which is then sent as `Authorization: Bearer`; `POST /api/v1/admin/logout` revokes it. A token expires after `jmqx.admin.panel.session.idleTimeoutSeconds` idle (default 30 minutes) or `absoluteTimeoutSeconds` after login (default 12 hours), and changing the password invalidates **every** token. HTTP Basic remains available for scripts and node reporting.
- Brute-force protection: after `login.maxFailures` failed logins from the same source address within `login.windowSeconds`, the client is locked out and receives HTTP 429 with `Retry-After` (starting at `baseLockSeconds`, doubling on each further failure, capped at `maxLockSeconds`). Password guesses through HTTP Basic count as well. The lockout is per source address rather than per account, so a third party cannot lock the real admin out with wrong passwords.
- CSRF protection for the console: non-GET API requests must be same-origin (checking `Sec-Fetch-Site` / `Origin` / `Host`) and must not use form content types (`application/x-www-form-urlencoded`, `multipart/form-data`, `text/plain`); anything else gets 403.
- Static resource paths of the console are hardened: `..` and control characters are resolved and rejected, so path traversals such as `/admin/%2e%2e/config/admin.yaml` return 404 (previously they could read other resources on the classpath).
- The console port supports TLS: `jmqx.admin.panel.tls.enabled` plus `tls.certChainFile` / `tls.privateKeyFile` (PEM, PKCS#8 private key, optionally unlocked with `tls.privateKeyPassword`).
- The console's v1 API parses JSON with Jackson instead of regular expressions, fixing mis-parsing of `\uXXXX` escapes, escaped backslashes and array elements containing commas.
- Passwords stored for JDBC / Redis authentication accept self-describing hash formats — `pbkdf2-sha256$<iterations>$<salt>$<hex>` (recommended), `sha256$<salt>$<hex>`, `sha512` / `sha1` and bcrypt (`$2a$` / `$2b$` / `$2y$`) — so rows can be migrated one at a time; plaintext comparison is constant-time as well. Password checks for built-in database users are all constant-time now.
- Rule engine: the regular expressions behind `regex_match` / `LIKE` are cached (no more `Pattern.compile` per message), and a malformed pattern counts as a non-match instead of failing the whole rule. Rule SQL parsing has a 256-level nesting limit, so overly deep expressions are rejected instead of throwing `StackOverflowError`. `replaceRules` compiles every rule before swapping, so a single invalid SQL statement no longer empties the rule set.
- Sample files in the repository root were cleaned up: `auth-users.txt` (which contained weak passwords and was referenced by no provider) was deleted, and `acl-rules.txt` is now a template without active rules — the trailing `allow * * #` is gone.
- The Docker image runs as the unprivileged user `jmqx` (uid 1000) with a `HEALTHCHECK` on `/healthz`; the Kubernetes manifests set `runAsNonRoot` and `fsGroup: 1000`.
- Admin plane:
  - `/api/v1/internal/*` no longer skips authentication: it requires admin credentials or the new `jmqx.admin.panel.internalToken` (header `X-Jmqx-Internal-Token`).
  - Request bodies are capped by `jmqx.admin.panel.maxRequestBodyBytes` (default 1 MiB); larger bodies get HTTP 413.
  - The console's default bind address changed from `0.0.0.0` to `127.0.0.1`; the Docker image and the Kubernetes manifests set `0.0.0.0` explicitly, and the Replicant LoadBalancer Service no longer exposes port 18081.
  - The admin password is compared in constant time (`MessageDigest.isEqual`).
- The authentication cache key changed from `clientId` alone to `clientId + username + password` (the password takes part as a SHA-256 digest), fixing both login with any password given a known clientId and the lockout of a real client by a single wrong password.
- An unknown type in `jmqx.auth.chain` / `jmqx.acl.chain` now fails startup instead of being skipped silently (previously, once every type was unknown, the chain degraded to allow_all).
- The will topic is ACL-checked against PUBLISH permission on CONNECT; when it is not allowed, the connection is refused (0x87 for MQTT 5, 5 for 3.1.1).
- Clients — superusers included — can no longer publish to topics prefixed with `$SYS/` or `$share/`, which prevents forging the console's `$SYS/dashboard` data.
- The console's live-data connection uses a `dashboardToken` generated randomly on every start (handed out by `/api/v1/admin/session`), and the admin password is no longer accepted on the MQTT listeners. Sessions with the `admin-` prefix can only subscribe to `$SYS/dashboard/#`; they can neither subscribe to other topics nor publish.
- On first start, if no password is configured explicitly (or the configured one is still the factory value `public`), a random admin password is generated and printed once in a WARN log entry; the Kubernetes manifests can inject a fixed password through the optional `JMQX_ADMIN_PASS`.
- Topics starting with `$` (such as `$SYS/...`) are no longer matched by a first-level `#` or `+` wildcard (MQTT-4.7.2-1), so broker-internal events are no longer leaked to `#` subscribers. The matchers for local subscriptions, global routing, the retained index, the rule engine, bridges and the file ACL behave consistently; explicit filters such as `$SYS/#` are unaffected.

### Added

- Internal: `AdminConsoleAuth` (the console's authentication layer: session tokens / Basic / internal token / login lockout / CSRF) and `ShutdownCoordinator` (shutdown ordering) were extracted from `AdminPanelServer` and `JmqxApplication` respectively; `MqttPropertiesCodec` persists MQTT 5 message properties; `TopicFilterValidator` unifies topic filter validation.
- Tests: regression tests for console login tokens / lockout / CSRF / path traversal / TLS, cluster slow-peer backpressure and resumption, persisted retained limits, 3.1.1 session expiry, rule engine depth limits and atomic replacement, password hash formats and more (183 in total).
- Tests: a process-level "SIGTERM under traffic" test (real JVM, exit code 143, no crash log), wire-level MQTT 5 conformance tests, and regression tests for session takeover, async storage ordering, WebSocket handshake / fragmentation, slow-consumer backpressure and more.
- `.mvn/jvm.config` with the built-in `--add-opens` compatibility flags (required since JDK 17).

### Changed

- The fat jar shrank from 146 MB to 87 MB: it no longer bundles the RocksDB native libraries for ppc64le / s390x / riscv64 / 32-bit / musl or the unused QUIC (HTTP/3) native library. Supported platforms are glibc Linux (amd64 / aarch64), macOS and Windows; Alpine images have to be built from source.
- The console's built-in user list gained a "Password hash" column (salted or not, PBKDF2 iteration count) and warns when a fast digest is in use, suggesting a switch to pbkdf2 / bcrypt.
- The cluster metadata path is `Raft-only` now; the in-memory pseudo-cluster gateway was removed.
- Shared subscriptions were upgraded to "two-level round-robin" semantics:
  - round-robin across nodes first,
  - then round-robin across the clients within a node.
- Cluster forwarding frames now carry delivery-plan semantics (regular subscriptions plus the set of shared groups).
- `PUBLISH` routing always consults the local subscription table, which avoids missed local deliveries during the global route propagation window.
- **Behavior change**: the default of `jmqx.broker.publish.noLocalEnabled` changed from `true` to `false`. The old default suppressed loopback for every client — clients never received their own publications, which contradicts the MQTT specification. The MQTT 5 No Local subscription option now always takes effect; subscriptions without it, and MQTT 3.1.1 clients, receive their own publications. Deployments that depend on the old behavior should set it to `true` explicitly.

### Fixed

- MQTT 5 protocol correctness:
  - When a clientId is taken over by a new connection, the old MQTT 5 connection first receives DISCONNECT `0x8E` (Session taken over); its will message, disconnect event and cache cleanup are handled as an "abnormal disconnect" and run exactly once.
  - On session resume, outbound inflight messages respect the client's Receive Maximum and the excess is sent once the window frees up; restoration of inbound QoS 2 state is limited the same way.
  - UNSUBACK carries a reason code per topic (0 on success); the payload used to be empty.
  - Retained message replay keeps the RETAIN flag (MQTT-3.3.1-9); the QoS was also lost on replay before.
  - SUBSCRIBE topic filters are validated per MQTT-4.7.3 / 4.8.2 and an invalid filter gets `0x8F` (an invalid `$share` group name or filter gets `0x9E` / `0x8F`); an empty topic name in PUBLISH gets DISCONNECT `0x82` and the connection is closed.
  - Inbound QoS 2 state and offline-queued messages carry MQTT 5 properties (payload format, message expiry, content type, response topic, correlation data, user properties) and are dropped on message expiry; retained commands replicated across nodes carry the expiry.
  - Keys of shared groups in the global subscription table are prefixed with the group-name length, fixing `a`+`bc` and `ab`+`c` hashing to the same entry.
  - Messages abandoned once QoS 1/2 retries are exhausted are counted (`jmqx_broker_inflight_abandoned_after_retries`) and logged at WARNING instead of being dropped silently.
- Cluster forwarding backpressure: when a peer stops reading, frames queue per stripe (at most 10000 per stripe) and are sent once the channel is writable again; only frames beyond the limit are dropped and counted (`jmqx_cluster_frames_dropped_slow_peer`). The write buffer used to grow without bound.
- Cluster forwarding connection race: when the connect-completion callback and a sending thread contended for a stripe lock, a second connection could be opened for the same stripe and frames of one topic were split across two TCP connections, reordering them. A new connection is now opened only when none is in progress.
- MQTT 3.1.1 persistent sessions (`cleanSession=0`) never expired before; they now expire after 7 days by default (`jmqx.broker.session.persistentExpirySeconds`, `0` means never). MQTT 5 sessions still follow their Session Expiry Interval.
- Persisted retained limits: `jmqx.retained.maxPersistedEntries` / `maxPersistedBytes` only constrained the hot cache before, while the retained set on disk could grow without bound. They now apply to disk as well, and `evict_lru` deletes the least recently used messages from disk (never the topic being written).
- RocksDB write failures are no longer log-only: they accumulate in the `jmqx_storage_rocksdb_write_failures` metric (a SEVERE log entry on the first failure and on every 100th one afterwards); added the `jmqx_retained_rejected_capacity`, `jmqx_retained_rejected_too_large` and `jmqx_broker_publish_dropped_not_writable` metrics.
- Idle shutdown time: the cluster transport, metadata gateway, Replicant sync client and endpoint servers no longer wait for a 2-second quiet period when shutting down their EventLoops, so an idle instance exits about 0.5 seconds after SIGTERM.
- `ChainedAclAuthorizer.close()` now closes every ACL provider in the chain (Redis connection pools and HTTP clients used to leak on shutdown); one provider failing to close does not affect the others.
- Graceful shutdown no longer crashes: the shutdown hook used to release RocksDB before stopping the network endpoints, so under traffic a SIGTERM let protocol threads call into RocksDB through freed native handles and the JVM died with SIGSEGV. Endpoints are now stopped first and their EventLoops awaited; handlers, cluster components and stores are then closed in order, with the RocksDB engine released last. Each step is isolated, and a failure in one does not prevent the remaining cleanup.
- The async storage executor no longer falls back to synchronous writes after it has been shut down (the direct trigger of the crash above).
- `exceptionCaught` no longer triggers disconnect cleanup on its own, and cleanup is idempotent per connection, fixing duplicated will publications.
- A Session Expiry Interval of `0xFFFFFFFF` (never expires) in an MQTT 5 CONNECT was parsed as 0, so the session was cleared right after the disconnect.
- Async storage writes are bound to a fixed worker thread per `clientId`: QoS 1/2 inflight and will writes of the same client no longer get lost or "resurrected" through cross-thread reordering.
- When draining the offline queue, the queued copy is now deleted only after the inflight record has been persisted (ordering of the async QoS 1 write is guaranteed by the shared work queue), closing the window in which a crash lost both copies.
- On takeover of a clientId, the old connection's disconnect cleanup is serialized with the creation of the new session and only deletes when the old session is still the current one. This fixes the old cleanup deleting the new session, wiping its state and leaking subscriptions. When a client reconnects before its session expires, the expiry callback no longer clears its state.
- The shared-group map in the global subscription table is now a concurrent container (the previous `HashMap` was modified concurrently on the lock-free optimistic read path).
- WebSocket endpoint: the handshake path accepts a query string (`/mqtt?username=...`; such requests used to get no response until the client timed out); other paths return 404 and non-upgrade requests 426; fragmented WebSocket messages are reassembled before MQTT decoding; the per-frame limit rose from 64 KiB to match the MQTT packet limit.
- MQTT 5: a PUBREL with an unknown packet id gets PUBCOMP `0x92`; a second CONNECT on an established connection gets DISCONNECT `0x82` and is closed (it used to re-run the connection flow, closing the connection from within and leaving the client without a reason).
- Slow-consumer backpressure: when a subscriber's socket buffer exceeds the high-water mark, QoS 0 messages are dropped and counted (`PublishRouter#qos0DroppedNotWritable`) and QoS 1/2 messages go into the session queue to be sent once the buffer is writable again; the write buffer used to grow without bound.
- Cluster metadata: empty Raft snapshots, which truncated the log, are disabled; every time a Replicant connects to Core it first receives a full route snapshot before entering the incremental stream, fixing lost routes on nodes that reconnected after a truncated log; node routes are cleaned up only once the member lease reports the node as down; a Replicant re-registers its local routes after reconnecting.
- Ambiguous naming in the ACL decision (`allowed` → `isDenied`).
- A consistency risk in the local fallback when a Replicant fails to commit metadata.
- Delayed the cleanup of offline access nodes so that zombie routes no longer linger.

### Documentation

- Configuration reference: added the console TLS / session / login lockout settings, `jmqx.broker.session.persistentExpirySeconds` and `jmqx.retained.maxPersistedEntries` / `maxPersistedBytes`; documented previously missing keys for storage and persistence (`jmqx.storage.*`), node reporting (`jmqx.admin.*`), built-in database authentication, cluster async forwarding and member leases, bridge connection pools and more; documented the hash formats for passwords stored in JDBC / Redis.
- The module count was corrected to 9 Maven modules; the design document notes that `jmqx-session` / `jmqx-router` and the like are logical subsystems rather than modules; the environment requirement is JDK 25 throughout.
- The `docs/README.md` index now covers the enterprise roadmap (renumbered from a duplicate `06-` to `11-`) and the 300k-connections milestone document.
- The console document gained a login and session section (tokens, lockout, CSRF, Basic) and the `/admin/login` / `logout` / `session` / `password` endpoints; the README explains that the image runs as an unprivileged user and which native libraries the fat jar contains.
- Configuration reference: removed `jmqx.auth.type` and `jmqx.auth.db.*`, which never took effect, in favor of the keys that are actually read — `jmqx.auth.mysql.*` / `jmqx.auth.postgresql.*`; added an admin console configuration chapter.
- The configuration reference gained `jmqx.broker.publish.noLocalEnabled`; the console document explains that the auth chain / ACL chain are imported from the local configuration on first start only and that the admin state store is authoritative afterwards.
- The documentation set was reorganized into Chinese volumes:
  - Concepts and architecture
  - Deployment and operations
  - Best practices
  - Complete configuration reference
  - Cluster failure-drill handbook
- Added `docs/README.md` as the documentation index page.

### Removed

- Unused code and invalid fallback paths in the cluster module, including `InMemoryMetadataCommandGateway`, `NoopMetadataCommandGateway` and `NoopMetadataReplicator`.

## [1.0.0] - Initial milestone

### Capabilities

- Basic MQTT / MQTTS / WS / WSS access.
- Session management, subscription management and basic routing.
- Retained message storage (RocksDB).
- Pluggable Auth/ACL (allow_all / http / file / redis / db).
- Basic message bridging (Kafka / RocketMQ / MySQL).

[Unreleased]: https://github.com/lcwSeven/jmqx/compare/v1.2.0...HEAD
[1.2.0]: https://github.com/lcwSeven/jmqx/compare/v1.1.0...v1.2.0
[1.1.0]: https://github.com/lcwSeven/jmqx/compare/v1.0.0...v1.1.0
[1.0.0]: https://github.com/lcwSeven/jmqx/releases/tag/v1.0.0
