# JMQX

**English** | [简体中文](README.zh-CN.md)

> A high-performance distributed MQTT 3.1.1 & 5.0 broker built on **Java 25 LTS + Netty 4.2 native transport (`io_uring` / Epoll / KQueue)** — engineered for massive IoT connectivity, low latency, and effortless Java team adoption.

[![CI](https://github.com/lcwSeven/jmqx/actions/workflows/ci.yml/badge.svg)](https://github.com/lcwSeven/jmqx/actions/workflows/ci.yml)
[![Website](https://img.shields.io/badge/Docs-lcwseven.github.io%2Fjmqx-00b173)](https://lcwseven.github.io/jmqx/)
[![Java](https://img.shields.io/badge/Java-25%20LTS-0284c7)](https://openjdk.org/)
[![Netty](https://img.shields.io/badge/Netty-4.2.22-6d28d9)](https://netty.io/)
[![Release](https://img.shields.io/github/v/release/lcwSeven/jmqx?label=Release)](https://github.com/lcwSeven/jmqx/releases)
[![GHCR](https://img.shields.io/badge/GHCR-ghcr.io%2Flcwseven%2Fjmqx-2496ed?logo=docker&logoColor=white)](https://github.com/lcwSeven/jmqx/pkgs/container/jmqx)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue)](LICENSE)

## Official Website & Documentation

All guides, deployment playbooks, tuning best practices, and configuration references are maintained on the official documentation portal (light/dark themes, instant full-text search, one-click code copy, and English/Chinese switching):

- **Official Website**: https://lcwseven.github.io/jmqx/
- **Download**: [v1.2.0 on GitHub Releases](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0) (`jmqx-v1.2.0.tar.gz` + `SHA256SUMS.txt`, needs JDK 25) · [install guide](https://lcwseven.github.io/jmqx/docs.html#download) · [all releases](https://github.com/lcwSeven/jmqx/releases)
- **Quick Start**: https://lcwseven.github.io/jmqx/docs.html#quickstart
- **Features Guide**: https://lcwseven.github.io/jmqx/docs.html#features
- **Deployment & Ops**: https://lcwseven.github.io/jmqx/docs.html#deployment
- **Best Practices**: https://lcwseven.github.io/jmqx/docs.html#best-practices
- **SPI Plugin Guide**: https://lcwseven.github.io/jmqx/docs.html#spi-plugins ([docs/SPI_GUIDE.md](docs/SPI_GUIDE.md))
- **Kubernetes & Helm**: https://lcwseven.github.io/jmqx/docs.html#kubernetes
- **Configuration Reference**: https://lcwseven.github.io/jmqx/docs.html#config
- **Changelog**: [CHANGELOG.md](CHANGELOG.md) (English, primary) · [CHANGELOG.zh-CN.md](CHANGELOG.zh-CN.md) (简体中文) — current release **v1.2.0** (`jmqx-spi` plugin framework, official Helm chart, OpenAPI 3.0.3, JMH benchmarks, and CI quality gates)
- **Architecture Design (Contributors)**: [docs/10-architecture-design.md](docs/10-architecture-design.md)
- **REST API (OpenAPI 3.0.3)**: [docs/openapi.yaml](docs/openapi.yaml)
- **Benchmarks & Interop Matrix**: [docs/BENCHMARKS.md](docs/BENCHMARKS.md) · [jmqx-bench/README.md](jmqx-bench/README.md)

## Key Capabilities

- **High-Throughput Native Networking**: MQTT, MQTTS, WebSocket, and WSS listeners built on native OS networking (`io_uring` / Epoll / KQueue) for massive concurrent connections and low-latency message delivery.
- **Built-In Message & Session Persistence**: Automatically persists offline messages, persistent sessions, retained messages, Last Will messages, and rules locally on disk — zero external database required to survive restarts.
- **MQTT 3.1.1 & 5.0 Ready**: Supports Topic Alias, Receive Maximum flow control, Will Delay, Subscription Identifiers, No Local, Retain As Published, Shared Subscriptions (`$share`), and message expiry.
- **Elastic Distributed Clustering**: Separates cluster state nodes (Core) from connection worker nodes (Replicant) with static or Kubernetes DNS discovery for effortless horizontal scaling.
- **SQL Rule Engine & Cloud-Native Operations**: Filter and transform device messages with SQL and forward straight to Kafka, MySQL/PostgreSQL, Webhooks, or MQTT topics; includes Web Console, Prometheus `/metrics`, REST API v2, and zero-downtime rolling upgrades.

## 30-Second Quick Start

### Pre-built Docker Image (Fastest)

```bash
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0
```

### Docker Compose (Recommended)

```bash
# Standalone broker (builds locally or pulls ghcr.io/lcwseven/jmqx:1.2.0)
docker compose up -d --build

# With Prometheus + Grafana dashboard (http://127.0.0.1:3000)
docker compose --profile monitoring up -d --build

# Local 3-Core + 1-Replicant cluster (+ optional --profile monitoring)
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

Multi-architecture images (`linux/amd64`, `linux/arm64`) are published automatically to `ghcr.io/lcwseven/jmqx` by the release workflow for new tags (e.g. `JMQX_IMAGE=ghcr.io/lcwseven/jmqx:1.2.0`).

The image runs as the unprivileged user `jmqx` (uid 1000) and has a `HEALTHCHECK` on the admin `/healthz` endpoint. Named volumes pick up the right ownership automatically; a bind-mounted data directory must be writable by uid 1000 first (`mkdir -p data && sudo chown -R 1000:1000 data`), and Kubernetes volumes need `fsGroup: 1000` (the manifests set it). The console password is generated on first start and printed once in the log; set `JMQX_ADMIN_PASSWORD` (Compose) or `-Djmqx.admin.auth.password` (JAR) to choose your own.

### Helm Chart (Kubernetes)

```bash
# Install published OCI chart from GHCR
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx --create-namespace

# Or install directly from a local checkout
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

The fat jar bundles native libraries for glibc Linux (amd64/aarch64), macOS and Windows only; ppc64le/s390x/riscv64, 32-bit and musl (Alpine) builds are excluded to keep it at ~90 MB.

Once started, open the web console at `http://127.0.0.1:18081/admin/` (the admin password is generated on first start and printed once in the log; set `-Djmqx.admin.auth.password` to choose your own), and check health/metrics at `/healthz`, `/readyz`, and `/metrics`. For production deployment and tuning guides, visit the **[Official Documentation](https://lcwseven.github.io/jmqx/docs.html#deployment)**.

## Repository Structure

- `jmqx-*`: 10 Maven modules (`spi` / `common` / `protocol` / `rule` / `plugin` / `cluster` / `core` / `transport` / `bench` / `app`)
- `examples/`: standalone developer examples (including [`spi-plugin-demo`](examples/spi-plugin-demo/README.md))
- `deploy/`: Kubernetes manifests, official Helm chart (`deploy/helm/jmqx`), Prometheus `ServiceMonitor`, and Grafana dashboard
- `website/`: Official website & bilingual docs portal source (auto-deployed to GitHub Pages via [.github/workflows/pages.yml](.github/workflows/pages.yml))
- `docs/`: Design specifications and contributor architecture notes (see [docs/README.md](docs/README.md))

## Contributing & Security

- **Contributing**: See [CONTRIBUTING.md](CONTRIBUTING.md) for local build instructions (`./mvnw -B test`), Checkstyle, JaCoCo coverage, and PR guidelines.
- **Security**: Please report vulnerabilities privately as described in [SECURITY.md](SECURITY.md).
- **Code of Conduct**: Participation is governed by [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md).

## License

Apache License 2.0 — see [LICENSE](LICENSE).
