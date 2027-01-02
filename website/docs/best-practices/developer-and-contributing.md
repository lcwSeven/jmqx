---
sidebar_position: 4
title: "Developer & Contributing Guide"
description: "10-module Maven architecture map, local build and CI verification commands (Spotless, Checkstyle, JaCoCo 60% floor, Testcontainers, 3rd-party interop), Docusaurus docs preview, and core contributor references."
---

JMQX is a Java 25 LTS multi-module Maven project built on Netty 4.2, SOFAJRaft, and RocksDB. This guide maps every module in the repository, documents the exact verification commands executed in CI, and points contributors to the architecture and style standards.

## Prerequisites

- **JDK 25 LTS** (build compiles with `--release 25`).
- **Docker** & **Docker Compose** (optional, required for `ExternalProvidersTestcontainersTest` and local cluster smoke tests).
- **Node.js 22+** (optional, for `mqttjs-interop.mjs` and previewing the Docusaurus documentation portal).
- No global Maven installation required—use the included `./mvnw` wrapper.

## 10-Module Maven Architecture Map

The root [`pom.xml`](https://github.com/lcwSeven/jmqx/blob/master/pom.xml) (`com.jmqx:jmqx:1.2.0`) organizes the codebase into 10 strict-dependency modules plus a standalone SPI example project:

```mermaid
flowchart TB
    SPI["jmqx-spi"] --> PROTO["jmqx-protocol"]
    COMMON["jmqx-common"] --> PROTO
    PROTO --> CORE["jmqx-core"]
    COMMON --> RULE["jmqx-rule"]
    SPI --> RULE
    PROTO --> PLUGIN["jmqx-plugin"]
    COMMON --> CLUSTER["jmqx-cluster"]
    CLUSTER --> CORE
    CORE --> TRANSPORT["jmqx-transport"]
    TRANSPORT --> APP["jmqx-app"]
    RULE --> APP
    PLUGIN --> APP
    COMMON --> BENCH["jmqx-bench"]
```

| Module | Purpose |
| :--- | :--- |
| `jmqx-spi` | Zero-dependency `ServiceLoader` contracts for lifecycle hooks, bridges, and custom rule sinks (see [SPI Plugins](../features/spi-plugins.md)) |
| `jmqx-common` | Shared utilities, logging facade (`Loggers`), and base configuration primitives |
| `jmqx-protocol` | Broker message handler and authentication/authorization SPI contracts |
| `jmqx-rule` | SQL rule parser, evaluator, and batched rule sinks (Webhook, Kafka, JDBC, Republish) |
| `jmqx-plugin` | Auth, ACL, and bridge implementations (Redis, MySQL, PostgreSQL, HTTP, Kafka, RocketMQ) |
| `jmqx-cluster` | Multi-Raft metadata consensus (SOFAJRaft), lease membership, sync, and zero-copy cross-node transport |
| `jmqx-core` | MQTT 3.1.1 / 5.0 broker engine, sessions, topic matching, QoS 0/1/2, unified RocksDB persistence, and tracing |
| `jmqx-transport` | Netty 4.2 native listeners (`io_uring`, `epoll`, `kqueue`, `nio`) for TCP, MQTTS, WebSocket, and WSS |
| `jmqx-bench` | Netty-based MQTT load generator (`JmqxBenchApplication`) and JMH `BrokerHotPathBenchmark` suite |
| `jmqx-app` | Runnable broker Fat JAR (`jmqx-app.jar`), REST API v2, Prometheus `/metrics`, and embedded Admin Console |
| `examples/spi-plugin-demo` | Standalone sample project demonstrating `BrokerLifecycleHook` and `RuleSinkPlugin` packaging & deployment |

### Key Toolchain & Dependency Versions

| Component | Version (from `pom.xml`) |
| :--- | :--- |
| Java release | `25` |
| Netty | `4.2.22.Final` |
| Caffeine / Lettuce / Jackson | `3.2.0` / `6.5.5.RELEASE` / `2.23.1` |
| Micrometer / OkHttp / SnakeYAML | `1.18.1` / `4.12.0` / `2.2` |
| SLF4J / Logback | `2.0.20` / `1.4.14` |
| JUnit Jupiter / JMH | `5.10.2` / `1.37` |
| `maven-compiler-plugin` / `maven-surefire-plugin` | `3.16.0` / `3.7.0` |
| `spotless-maven-plugin` | `3.12.0` |
| `maven-checkstyle-plugin` / Checkstyle | `3.6.0` / `10.21.4` |
| `jacoco-maven-plugin` | `0.8.14` |

## Local Build & CI Verification Commands

Every pull request runs `.github/workflows/ci.yml`. Mirror the exact checks locally before opening a PR:

### 1. Formatting, Checkstyle, Unit Tests & JaCoCo Coverage

```bash
# Auto-format Java files, insert Apache 2.0 license headers, and sort imports
./mvnw -B spotless:apply

# Verify formatting only (enforced during Maven validate phase)
./mvnw -B spotless:check

# Run Checkstyle rules (config/checkstyle/checkstyle.xml) on main and test sources
./mvnw -B checkstyle:check

# Full CI gate: Spotless + Checkstyle + compile + tests + JaCoCo XML/HTML reports
./mvnw -B clean test
```

JaCoCo coverage reports are generated at `<module>/target/site/jacoco/`. CI enforces a **60% minimum total line coverage floor** across all modules—builds fail if total line coverage drops below `60.0%`.

### 2. Packaging & Standalone SPI Example

```bash
# Build runnable Fat JAR (jmqx-app/target/jmqx-app.jar)
./mvnw -B -pl jmqx-app -am -DskipTests package

# Install jmqx-spi locally and test the standalone SPI demo plugin
./mvnw -B -pl jmqx-spi -am -DskipTests install
./mvnw -B -f examples/spi-plugin-demo/pom.xml test
```

### 3. Testcontainers Integration Suite

`ExternalProvidersTestcontainersTest` spins up real `redis:7-alpine`, `postgres:16-alpine`, and `apache/kafka-native:3.8.0` containers via Testcontainers `1.21.4` to verify `RedisAuthProvider`, `RedisAclAuthorizer`, `JdbcAuthProvider`, `JdbcBatchedRuleSink`, `KafkaBatchedRuleSink`, and `KafkaMessageBridge`.

```bash
# Requires a running local Docker daemon (automatically skipped when Docker is stopped)
./mvnw -B -pl jmqx-plugin -Dtest=ExternalProvidersTestcontainersTest test
```

### 4. Third-Party Client Interoperability Suites

```bash
# Eclipse Paho MQTT v3 & v5 (TCP, WebSocket, MQTT 5.0 properties, $share, LWT, 0x8E takeover)
./mvnw -B -pl jmqx-app -Dtest=PahoMqttInteropTest test

# MQTT.js 5.x interop (Node.js 22)
node scripts/interop/mqttjs-interop.mjs

# Mosquitto CLI interop (mosquitto_pub / mosquitto_sub)
./scripts/interop/mosquitto-interop.sh
```

See [Benchmarks & Tuning](./benchmarks-and-tuning.md) for the reproducible `jmqx-bench` and JMH commands.

### 5. Documentation Portal Preview (Docusaurus 3)

Preview both English and Simplified Chinese docs locally before pushing documentation changes:

```bash
cd website
npm install
npm start          # Dev server with hot reload (default locale)
npm run build      # Strict production build validating broken links & all locales
```

:::note Git blame hygiene
Run `git config blame.ignoreRevsFile .git-blame-ignore-revs` once per clone so bulk formatting commits do not obscure behavioral history in `git blame`.
:::

## Core Engineering & Governance References

- **Architecture Design**: [`docs/10-architecture-design.md`](https://github.com/lcwSeven/jmqx/blob/master/docs/10-architecture-design.md) — layering invariants, Multi-Raft state machines, and hot-path design.
- **Java Code Style Standard**: [`docs/CODE_STYLE.md`](https://github.com/lcwSeven/jmqx/blob/master/docs/CODE_STYLE.md) — formatting, import order, `<= 600`-line class cohesion target, Netty `EventLoop` non-blocking rules, and `ByteBuf` ownership discipline.
- **Contributing Workflow**: [`CONTRIBUTING.md`](https://github.com/lcwSeven/jmqx/blob/master/CONTRIBUTING.md) — Conventional Commits (`feat(core): ...`, `fix(cluster): ...`, `docs: ...`), PR checklist, and review flow.
- **Security Policy**: [`SECURITY.md`](https://github.com/lcwSeven/jmqx/blob/master/SECURITY.md) — supported versions (`1.2.x`), private vulnerability reporting via GitHub Security Advisories, and response SLAs.

:::tip Pull request golden rule
Never block Netty `EventLoop` threads on disk I/O, RocksDB writes, JDBC/Redis/HTTP calls, or Raft consensus, and always guard `ByteBuf` lifetimes with `try`/`finally` or `ReferenceCountUtil.safeRelease(...)`.
:::
