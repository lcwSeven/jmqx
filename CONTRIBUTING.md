# Contributing to JMQX

Thank you for your interest in contributing to JMQX!

## Prerequisites

- **JDK 25 LTS** (required for compiling and running tests)
- **Docker** & **Docker Compose** (optional, for container and cluster testing)
- No global Maven installation is required — use the included Maven Wrapper (`./mvnw`).

## Repository Layout

| Module | Purpose |
| :--- | :--- |
| `jmqx-spi` | Zero-dependency ServiceLoader contracts for lifecycle hooks, bridges, and rule sinks |
| `jmqx-common` | Shared utilities and base configuration primitives |
| `jmqx-protocol` | Broker message handler and authentication SPI contracts |
| `jmqx-rule` | SQL rule parser, evaluator, and batched sinks |
| `jmqx-plugin` | Auth, ACL, and bridge implementations (Redis, JDBC, HTTP, Kafka, RocketMQ, MySQL) |
| `jmqx-cluster` | Multi-Raft consensus (SOFAJRaft), membership, metadata sync, and cross-node transport |
| `jmqx-core` | MQTT 3.1.1 / 5.0 broker engine, sessions, routing, QoS, RocksDB persistence, and tracing |
| `jmqx-transport` | Netty 4.2 native listeners (TCP/TLS/WebSocket/WSS) |
| `jmqx-bench` | Load generation client and JMH hot-path microbenchmarks |
| `jmqx-app` | Runnable broker application, REST API v2, Prometheus metrics, and Admin Console |

See [docs/10-architecture-design.md](docs/10-architecture-design.md) for architecture details.

## Building & Testing

```bash
# Run Checkstyle, compile all modules, execute tests, and generate JaCoCo coverage reports
./mvnw -B test

# Run Checkstyle only
./mvnw -B checkstyle:check

# Package the runnable fat JAR
./mvnw -B -pl jmqx-app -am -DskipTests package
```

JaCoCo XML/HTML coverage reports are written to `<module>/target/site/jacoco/`.

## Code Style & Quality Guidelines

- Read and follow [docs/CODE_STYLE.md](docs/CODE_STYLE.md) (formatting, license headers, import order, Netty/concurrency rules, logging, and testing).
- The repository includes `.editorconfig`, **Spotless** (Apache 2.0 header, import order, whitespace), and **Checkstyle** (`config/checkstyle/checkstyle.xml`).
- Run `./mvnw -B spotless:apply` to auto-format Java files and `./mvnw -B spotless:check` to verify formatting locally.
- Configure Git to skip bulk formatting commits in blame output: `git config blame.ignoreRevsFile .git-blame-ignore-revs`.
- Add unit or integration tests for new behavior and bug fixes.
- Write code comments, Javadocs, and commit messages in English.
- Keep documentation (`docs/`, `website/`, `CHANGELOG.md`) updated when changing configuration, APIs, or user-visible behavior.

## Commit & Pull Request Workflow

1. Fork the repository and create a branch from `master`.
2. Use [Conventional Commits](https://www.conventionalcommits.org/) (e.g., `feat(core): ...`, `fix(cluster): ...`, `docs: ...`, `ci: ...`).
3. Ensure `./mvnw -B test` passes locally.
4. Open a Pull Request describing the motivation, changes, and verification steps.
5. Note that first-time contributor PRs require maintainer approval before GitHub Actions workflows run.

## Reporting Bugs or Security Issues

- For general bugs and feature requests, please use the GitHub Issue templates.
- For security vulnerabilities, please follow [SECURITY.md](SECURITY.md) instead of opening a public issue.
