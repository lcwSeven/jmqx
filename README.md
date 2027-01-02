<div align="center">

<p><img src="docs/assets/logo.svg" alt="JMQX" width="96" /></p>

<p><strong>The open-source MQTT IoT messaging platform for Java teams</strong><br />
Pure Java · Zero external dependencies · Built-in visual console &amp; SQL rules · Elastic clustering</p>

<p>
  <strong>English</strong> | <a href="README.zh-CN.md">简体中文</a>
</p>

<p>
  <a href="https://lcwseven.github.io/jmqx/">Website</a> ·
  <a href="https://lcwseven.github.io/jmqx/docs/introduction/overview">Documentation</a> ·
  <a href="docs/BENCHMARKS.md">Benchmarks</a> ·
  <a href="https://lcwseven.github.io/jmqx/docs/quick-start/download">Download</a> ·
  <a href="https://github.com/lcwSeven/jmqx/releases">Releases</a>
</p>

<p>
  <a href="https://github.com/lcwSeven/jmqx/actions/workflows/ci.yml"><img src="https://github.com/lcwSeven/jmqx/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <a href="https://github.com/lcwSeven/jmqx/actions/workflows/codeql.yml"><img src="https://github.com/lcwSeven/jmqx/actions/workflows/codeql.yml/badge.svg" alt="CodeQL" /></a>
  <a href="https://lcwseven.github.io/jmqx/"><img src="https://img.shields.io/badge/Docs-lcwseven.github.io%2Fjmqx-00b173" alt="Docs Portal" /></a>
  <a href="https://openjdk.org/"><img src="https://img.shields.io/badge/Java-25%20LTS-0284c7" alt="Java 25 LTS" /></a>
  <a href="https://netty.io/"><img src="https://img.shields.io/badge/Netty-4.2.22-6d28d9" alt="Netty 4.2.22" /></a>
  <a href="https://github.com/lcwSeven/jmqx/releases"><img src="https://img.shields.io/github/v/release/lcwSeven/jmqx?label=Release" alt="Release" /></a>
  <a href="https://github.com/lcwSeven/jmqx/pkgs/container/jmqx"><img src="https://img.shields.io/badge/GHCR-ghcr.io%2Flcwseven%2Fjmqx-2496ed?logo=docker&amp;logoColor=white" alt="GHCR" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue" alt="License" /></a>
</p>

</div>

---

## Why JMQX?

Most messaging brokers force Java teams to choose between operational familiarity and modern performance. JMQX delivers both out of the box:

- **Pure Java 25 Native Stack**: Built on **Java 25 LTS** (ZGC, Compact Object Headers, Virtual Threads for isolated blocking I/O) and **Netty 4.2 native transports** (`io_uring` / Epoll / KQueue) — high throughput and low tail latency with zero language barrier for JVM teams.
- **Zero-External-Dependency Persistence**: Automatically persists QoS 1/2 inflight messages, offline queues, persistent sessions, retained messages, Last Will messages, SQL rules, and console state locally on disk. Choose `strict`, `balanced` (default), or `memory_first` durability per workload.
- **Cloud-Native Core + Replicant Clustering**: Separates stateful **Core** nodes (Multi-Raft metadata replication with compacted snapshots & log truncation) from stateless **Replicant** edge nodes for horizontal connection scaling. Includes static and Kubernetes DNS discovery, an official Helm chart, `/healthz` `/readyz` `/metrics` probes, and graceful connection draining.
- **All-in-One IoT Platform + Zero-Dependency SPI**: Unified **MQTT / MQTTS / WebSocket / WSS** listeners, SQL Rule Engine with isolated micro-batch sinks (**Kafka, PostgreSQL, MySQL, Webhook, MQTT republish**), chained Auth/ACL (built-in DB, file, HTTP, Redis, MySQL, PostgreSQL), built-in Web Console with **Live Log Tracing**, OpenAPI 3.0.3 REST API v2, Grafana dashboard, and `jmqx-spi` extensions via Java `ServiceLoader`.

## Architecture at a Glance

<p align="center">
  <picture>
    <source media="(prefers-color-scheme: dark)" srcset="docs/assets/architecture-dark.svg" />
    <source media="(prefers-color-scheme: light)" srcset="docs/assets/architecture-light.svg" />
    <img src="docs/assets/architecture-light.svg" alt="JMQX Cloud-Native Distributed Architecture" width="100%" />
  </picture>
</p>

## Interoperability & Benchmark Suite

**CI-Verified Interoperability & Integrations**: Eclipse Paho MQTT v3 & v5 (TCP/WS) · MQTT.js 5.x (TCP/WS) · Mosquitto CLI (v3.1.1/v5.0) · Testcontainers (**Redis**, **PostgreSQL**, **Apache Kafka**) — all enforced in [`.github/workflows/ci.yml`](.github/workflows/ci.yml).

JMQX ships a reproducible benchmark suite (`jmqx-bench` + JMH microbenchmarks) so you can measure real throughput, tail latency, and memory directly on your target Linux servers. See **[docs/BENCHMARKS.md](docs/BENCHMARKS.md)** for methodology and local development reference data.

```bash
# Reproduce end-to-end benchmarks + forked JMH microbenchmarks on your target hardware
./scripts/bench/run-reproducible-bench.sh
```

## 30-Second Quick Start

### Docker (Fastest)

```bash
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0
```

### Docker Compose

```bash
# Standalone broker (builds locally or set JMQX_IMAGE=ghcr.io/lcwseven/jmqx:1.2.0)
docker compose up -d --build

# Standalone + Prometheus + Grafana dashboard (http://127.0.0.1:3000)
docker compose --profile monitoring up -d --build

# Local 3-Core + 1-Replicant cluster (+ optional --profile monitoring)
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

Multi-arch images (`linux/amd64`, `linux/arm64`) run as non-root user `jmqx` (`uid 1000`) with a `/healthz` `HEALTHCHECK`. For bind-mounted host directories run `mkdir -p data && sudo chown -R 1000:1000 data` first (Kubernetes manifests already set `fsGroup: 1000`).

### Kubernetes (Helm Chart)

```bash
# Install published OCI chart from GHCR
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx --create-namespace

# Or install from a local checkout
helm install jmqx ./deploy/helm/jmqx -n jmqx --create-namespace
```

### JDK 25 Fat JAR

```bash
./mvnw -B -pl jmqx-app -am -DskipTests package
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -jar jmqx-app/target/jmqx-app.jar
```

> **After startup**: open the Web Console at `http://127.0.0.1:18081/admin/` (the admin password is generated on first start and printed once in the log; override with `JMQX_ADMIN_PASSWORD` or `-Djmqx.admin.auth.password`). Health probes and metrics are exposed at `/healthz`, `/readyz`, and `/metrics`.

## Documentation & Resources

| Area | Link |
| :--- | :--- |
| **Quick Start & Downloads** | [Quick Start](https://lcwseven.github.io/jmqx/docs/quick-start/installation) · [Download v1.2.0](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0) · [Install Guide](https://lcwseven.github.io/jmqx/docs/quick-start/download) |
| **Features & Protocol** | [Domain Model](https://lcwseven.github.io/jmqx/docs/domain-model/overview) · [Features Guide](https://lcwseven.github.io/jmqx/docs/features/retained-and-will) · [Configuration Reference](https://lcwseven.github.io/jmqx/docs/best-practices/configuration-reference) |
| **Operations & Cloud-Native** | [Cluster Deployment](https://lcwseven.github.io/jmqx/docs/deployment-and-ops/cluster-deployment) · [Kubernetes & Helm](https://lcwseven.github.io/jmqx/docs/deployment-and-ops/kubernetes-and-helm) · [Best Practices](https://lcwseven.github.io/jmqx/docs/best-practices/client-best-practices) |
| **Extensibility (`jmqx-spi`)** | [SPI Portal Guide](https://lcwseven.github.io/jmqx/docs/features/spi-plugins) · [docs/SPI_GUIDE.md](docs/SPI_GUIDE.md) · [examples/spi-plugin-demo](examples/spi-plugin-demo/README.md) |
| **Benchmarks & API Specs** | [docs/BENCHMARKS.md](docs/BENCHMARKS.md) · [jmqx-bench/README.md](jmqx-bench/README.md) · [OpenAPI 3.0.3](docs/openapi.yaml) |
| **Contributors & Releases** | [Architecture Design](docs/10-architecture-design.md) · [Code Style](docs/CODE_STYLE.md) · [CHANGELOG.md](CHANGELOG.md) ([中文](CHANGELOG.zh-CN.md)) |

## Repository Structure

- `jmqx-*` — 10 Maven modules: `spi`, `common`, `protocol`, `rule`, `plugin`, `cluster`, `core`, `transport`, `bench`, `app`
- `examples/` — standalone developer examples (including [`spi-plugin-demo`](examples/spi-plugin-demo/README.md))
- `deploy/` — official Helm chart (`deploy/helm/jmqx`), raw Kubernetes manifests, Compose stacks, Prometheus `ServiceMonitor`, and Grafana dashboard
- `scripts/` — reproducible benchmark runner (`scripts/bench/`), MQTT.js & Mosquitto interop suites (`scripts/interop/`), and local multi-node cluster scripts (`scripts/local-cluster/`)
- `website/` — official bilingual website and documentation portal (auto-deployed to GitHub Pages)
- `docs/` — architecture notes, benchmarks, SPI guide, OpenAPI 3.0.3 spec, and documentation index ([docs/README.md](docs/README.md))

## Contributing, Security & License

- **Contributing**: See [CONTRIBUTING.md](CONTRIBUTING.md) for local build checks (`./mvnw -B test`), Spotless, Checkstyle, JaCoCo coverage gates, and PR guidelines.
- **Security**: Please report vulnerabilities privately as described in [SECURITY.md](SECURITY.md).
- **Code of Conduct**: Participation is governed by [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).
- **License**: Released under the [Apache License 2.0](LICENSE).
