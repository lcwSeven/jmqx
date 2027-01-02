# JMQX

**English** | [简体中文](README.zh-CN.md)

> A high-performance distributed MQTT 3.1.1 & 5.0 broker built on **Java 25 LTS + Netty 4.2 native transport (`io_uring` / Epoll / KQueue)** — engineered for massive IoT connectivity, low latency, and effortless Java team adoption.

[![Website](https://img.shields.io/badge/Docs-lcwseven.github.io%2Fjmqx-00b173)](https://lcwseven.github.io/jmqx/)
[![Java](https://img.shields.io/badge/Java-25%20LTS-0284c7)](https://openjdk.org/)
[![Netty](https://img.shields.io/badge/Netty-4.2.22-6d28d9)](https://netty.io/)
[![Release](https://img.shields.io/github/v/release/lcwSeven/jmqx?label=Release)](https://github.com/lcwSeven/jmqx/releases)
[![License](https://img.shields.io/badge/License-See%20LICENSE-475569)](LICENSE)

## Official Website & Documentation

All guides, deployment playbooks, tuning best practices, and configuration references are maintained on the official documentation portal (light/dark themes, instant full-text search, one-click code copy, and English/Chinese switching):

- **Official Website**: https://lcwseven.github.io/jmqx/
- **Download**: [v1.1.0 on GitHub Releases](https://github.com/lcwSeven/jmqx/releases/tag/v1.1.0) (`jmqx-v1.1.0.tar.gz` + `SHA256SUMS.txt`, needs JDK 25) · [install guide](https://lcwseven.github.io/jmqx/docs.html#download) · [all releases](https://github.com/lcwSeven/jmqx/releases)
- **Quick Start**: https://lcwseven.github.io/jmqx/docs.html#quickstart
- **Features Guide**: https://lcwseven.github.io/jmqx/docs.html#features
- **Deployment & Ops**: https://lcwseven.github.io/jmqx/docs.html#deployment
- **Best Practices**: https://lcwseven.github.io/jmqx/docs.html#best-practices
- **Configuration Reference**: https://lcwseven.github.io/jmqx/docs.html#config
- **Changelog**: [CHANGELOG.md](CHANGELOG.md) (English, primary) · [CHANGELOG.zh-CN.md](CHANGELOG.zh-CN.md) (简体中文) — current release **v1.1.0** (protocol conformance, reliability and console security hardening; read the upgrade notes before updating from 1.0.0)
- **Architecture Design (Contributors)**: [docs/10-architecture-design.md](docs/10-architecture-design.md)

## Key Capabilities

- **High-Throughput Native Networking**: MQTT, MQTTS, WebSocket, and WSS listeners built on native OS networking (`io_uring` / Epoll / KQueue) for massive concurrent connections and low-latency message delivery.
- **Built-In Message & Session Persistence**: Automatically persists offline messages, persistent sessions, retained messages, Last Will messages, and rules locally on disk — zero external database required to survive restarts.
- **MQTT 3.1.1 & 5.0 Ready**: Supports Topic Alias, Receive Maximum flow control, Will Delay, Subscription Identifiers, No Local, Retain As Published, Shared Subscriptions (`$share`), and message expiry.
- **Elastic Distributed Clustering**: Separates cluster state nodes (Core) from connection worker nodes (Replicant) with static or Kubernetes DNS discovery for effortless horizontal scaling.
- **SQL Rule Engine & Cloud-Native Operations**: Filter and transform device messages with SQL and forward straight to Kafka, MySQL/PostgreSQL, Webhooks, or MQTT topics; includes Web Console, Prometheus `/metrics`, REST API v2, and zero-downtime rolling upgrades.

## 30-Second Quick Start

### Docker

```bash
docker build -t jmqx:1.1.0 .
docker run --rm -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data jmqx:1.1.0
```

The image runs as the unprivileged user `jmqx` (uid 1000) and has a `HEALTHCHECK` on the admin `/healthz` endpoint. A named volume (as above) picks up the right ownership automatically; a bind-mounted data directory must be writable by uid 1000 first (`mkdir -p data && sudo chown -R 1000:1000 data`), and Kubernetes volumes need `fsGroup: 1000` (the manifests set it). The console password is generated on first start and printed once in the log; set `-Djmqx.admin.auth.password` to choose your own.

### JDK 25 Fat JAR

```bash
mvn -B -pl jmqx-app -am -DskipTests package
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -jar jmqx-app/target/jmqx-app.jar
```

The fat jar bundles native libraries for glibc Linux (amd64/aarch64), macOS and Windows only; ppc64le/s390x/riscv64, 32-bit and musl (Alpine) builds are excluded to keep it at ~90 MB.

Once started, open the web console at `http://127.0.0.1:18081/admin/` (the admin password is generated on first start and printed once in the log; set `-Djmqx.admin.auth.password` to choose your own), and check health/metrics at `/healthz`, `/readyz`, and `/metrics`. For production deployment and tuning guides, visit the **[Official Documentation](https://lcwseven.github.io/jmqx/docs.html#deployment)**.

## Repository Structure

- `jmqx-*`: 9 Maven modules (`common` / `protocol` / `rule` / `plugin` / `cluster` / `core` / `transport` / `bench` / `app`)
- `deploy/`: Kubernetes StatefulSet / Deployment / HPA manifests, Prometheus `ServiceMonitor`, and Grafana dashboard
- `website/`: Official website & bilingual docs portal source (auto-deployed to GitHub Pages via [.github/workflows/pages.yml](.github/workflows/pages.yml))
- `docs/`: Design specifications and contributor architecture notes (see [docs/README.md](docs/README.md))

## License

See [LICENSE](LICENSE).
