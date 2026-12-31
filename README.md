# JMQX v2

**English** | [简体中文](README.zh-CN.md)

> A high-performance distributed MQTT 3.1.1 & 5.0 broker built on **Java 25 LTS + Netty 4.2 native transport (`io_uring` / Epoll / KQueue)** — engineered to match and replace EMQX 5.x.

[![Website](https://img.shields.io/badge/Docs-lcwseven.github.io%2Fjmqx-00b173)](https://lcwseven.github.io/jmqx/)
[![Java](https://img.shields.io/badge/Java-25%20LTS-0284c7)](https://openjdk.org/)
[![Netty](https://img.shields.io/badge/Netty-4.2.5-6d28d9)](https://netty.io/)
[![License](https://img.shields.io/badge/License-See%20LICENSE-475569)](LICENSE)

## Official Website & Documentation

All guides, deployment playbooks, tuning best practices, and configuration references are maintained on the official documentation portal (light/dark themes, instant full-text search, one-click code copy, and English/Chinese switching):

- **Official Website**: https://lcwseven.github.io/jmqx/
- **Quick Start**: https://lcwseven.github.io/jmqx/docs.html#quickstart
- **Features Guide**: https://lcwseven.github.io/jmqx/docs.html#features
- **Deployment & Ops**: https://lcwseven.github.io/jmqx/docs.html#deployment
- **Best Practices**: https://lcwseven.github.io/jmqx/docs.html#best-practices
- **Configuration Reference**: https://lcwseven.github.io/jmqx/docs.html#config
- **Architecture Blueprint**: [docs/10-v2-architecture-design.md](docs/10-v2-architecture-design.md)

## Key Capabilities

- **Native Transport & Zero-Copy Fan-Out**: Four listeners (MQTT / MQTTS / WS / WSS) share a Netty 4.2 native `MultiThreadIoEventLoopGroup`, with QoS 0 pre-encoded broadcast frames and lock-free two-tier routing (O(1) exact map + regex-free Trie).
- **Unified 9-CF RocksDB Storage**: Shared 64 MB block cache with LZ4 compression; `cf_mqueue` offline queues, `cf_session` subscription snapshots, and `cf_admin` SQL rules survive restarts automatically.
- **MQTT 3.1.1 & 5.0 Core Alignment**: Supports `Topic Alias`, `Receive Maximum` flow control, `Will Delay`, `Subscription Identifier`, `No Local`, `Retain As Published`, and message expiry.
- **Cluster 2.0 Multi-Raft Consensus**: `ConsensusEngine` SPI + SOFAJRaft Multi-Raft, full-duplex multiplexed RPC, striped TLV data plane, and Kubernetes `dns://` lease discovery.
- **SQL Rule Engine & Cloud-Native Ops**: EMQX-style compiled AST, isolated micro-batch sinks (`republish / webhook / kafka / jdbc / log`), Prometheus `/metrics`, REST API v2, and `DISCONNECT(0x8B)` graceful drain.

## 30-Second Quick Start

### Docker

```bash
docker build -t jmqx:2.2.0 .
docker run --rm -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v $(pwd)/data:/opt/jmqx/data jmqx:2.2.0
```

### JDK 25 Fat JAR

```bash
mvn -B -pl jmqx-app -am -DskipTests package
java -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -jar jmqx-app/target/jmqx-app.jar
```

Once started, open the web console at `http://127.0.0.1:18081/admin/` (default credentials: `admin / public`), and check health/metrics at `/healthz`, `/readyz`, and `/metrics`. For production deployment and tuning guides, visit the **[Official Documentation](https://lcwseven.github.io/jmqx/docs.html#deployment)**.

## Repository Structure

- `jmqx-*`: 10 Maven modules (`common` / `protocol` / `rule` / `plugin` / `cluster` / `core` / `transport` / `bench` / `app`)
- `deploy/`: Kubernetes StatefulSet / Deployment / HPA manifests, Prometheus `ServiceMonitor`, and Grafana dashboard
- `website/`: Official website & bilingual docs portal source (auto-deployed to GitHub Pages via [.github/workflows/pages.yml](.github/workflows/pages.yml))
- `docs/`: Architecture design specifications and technical notes (see [docs/README.md](docs/README.md))

## License

See [LICENSE](LICENSE).
