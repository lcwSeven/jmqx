---
sidebar_position: 1
title: "Download JMQX"
description: "Download JMQX v1.2.0 pre-built release archives, multi-arch GHCR container images, Helm OCI charts, or build from source on JDK 25 LTS."
---

Get JMQX `v1.2.0` from pre-built GitHub Release archives, multi-architecture container images, official Helm OCI charts, or a local source build. This page helps you pick the right distribution artifact for your runtime, verify its integrity, and inspect its layout before starting the broker.

:::tip[Recommended Starting Path]
If you want to evaluate JMQX locally in under two minutes with zero JDK setup, pull the pre-built container image (`ghcr.io/lcwseven/jmqx:1.2.0`). For bare-metal servers or custom JVM tuning, use the release archive (`jmqx-v1.2.0.tar.gz`) with OpenJDK / Temurin **25 LTS**.
:::

## Distribution Artifacts (`v1.2.0`) {#dl-artifacts}

Every `v*` tag triggers automated builds that publish release archives, multi-arch container images, and Helm Chart OCI artifacts together:

| Artifact | Location / Identifier | Size / Architecture | Best For |
| --- | --- | --- | --- |
| Release Archive | `jmqx-v1.2.0.tar.gz` ([GitHub Releases ↗](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0)) | ~90 MB (executable JAR + config + deploy templates) | Bare-metal Linux/macOS/Windows, systemd, custom JVM flags |
| Checksum File | `SHA256SUMS.txt` (alongside the release archive) | SHA-256 digest manifest | Integrity verification before extraction |
| Container Image | `ghcr.io/lcwseven/jmqx:1.2.0` | `linux/amd64` and `linux/arm64` | Local evaluation, Docker Compose, container orchestrators |
| Helm Chart (OCI) | `oci://ghcr.io/lcwseven/charts/jmqx` (`--version 1.2.0`) | Helm v3 chart (Core + Replicant) | Production Kubernetes clusters |
| Source Repository | `https://github.com/lcwSeven/jmqx.git` | Multi-module Maven build with `./mvnw` | Custom builds, SPI plugin development, latest `master` |

## Platform & Runtime Support Matrix {#dl-matrix}

| Item | Supported | Notes |
| --- | --- | --- |
| Current Release | `1.2.0` | Built on Java 25 LTS and Netty 4.2.22; previous release `1.1.0` |
| JDK Runtime | OpenJDK / Temurin **25 LTS** | Required when running `jmqx-app.jar` directly; not needed when using Docker |
| Container Runtime | Docker 24+ / containerd | Multi-arch images run as unprivileged user `jmqx` (uid `1000`) |
| Linux (`x86_64` / `arm64`) | **glibc-based** distributions only | Native transports (`io_uring` / Epoll) enabled automatically. **Alpine Linux (musl) is NOT supported** |
| macOS (`arm64` / `x86_64`) | Supported | Native KQueue transport enabled automatically |
| Windows (`x86_64`) | Supported | Runs with JDK 25 using standard NIO transport |
| Kubernetes | `1.24+` with Helm v3 | See [Kubernetes & Helm](../deployment-and-ops/kubernetes-and-helm.md) for StatefulSet, HPA, and PDB setup |

:::warning[Alpine / musl Containers Are Not Supported]
Both the release archive and the official container image bundle native libraries compiled against **glibc** (RocksDB JNI and Netty native transports). Do **not** repackage `jmqx-app.jar` into an Alpine (`musl`) base image; use a glibc-based JRE 25 image such as `eclipse-temurin:25-jre` instead.
:::

## Download & Verify the Release Archive {#dl-releases}

Always verify `SHA256SUMS.txt` after downloading so corrupted or truncated archives are caught before startup:

```bash title="Download, verify SHA-256, and extract (Linux / macOS)"
TAG=v1.2.0
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/${TAG}/jmqx-${TAG}.tar.gz"
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/${TAG}/SHA256SUMS.txt"

# Verify checksum (Linux)
sha256sum -c SHA256SUMS.txt
# On macOS, use:
# shasum -a 256 -c SHA256SUMS.txt

# Extract archive
tar -xzf "jmqx-${TAG}.tar.gz" && cd "jmqx-${TAG}"
```

Expected checksum output:

```text
jmqx-v1.2.0.tar.gz: OK
```

### Extracted Archive Directory Layout {#dl-layout}

```text
jmqx-v1.2.0/
├── jmqx-app.jar          # Executable broker server with embedded Admin Console
├── config/               # Default YAML configuration templates
│   ├── admin.yaml        # Console host/port, session/login policy, RocksDB admin state
│   ├── broker.yaml       # MQTT TCP/MQTTS/WS/WSS listeners, TLS, rate limits
│   ├── cluster.yaml      # Core / Replicant topology and Raft settings
│   ├── retained.yaml     # Retained message persistence & limits
│   ├── rules.yaml        # Declarative SQL rule engine definitions
│   ├── security-acl.yaml # ACL chain, defaultAllow, File/Redis/HTTP backends
│   ├── security-auth.yaml# Auth chain, Built-in DB/Redis/JDBC/HTTP backends
│   ├── bridge.yaml       # Kafka, RocketMQ, and MySQL bridge configuration
│   └── shared.yaml       # Shared subscription load-balancing settings
├── deploy/               # Docker Compose, Kubernetes manifests, Helm chart, Grafana dashboards
├── README.md
└── LICENSE
```

:::note[Default Config Override Rule]
On startup, JMQX reads its built-in defaults from the JAR classpath and merges external overrides if provided (for example `-Djmqx.rules.file=/path/to/rules.yaml`). Edit copied templates from `config/` rather than modifying files inside the JAR.
:::

## Container Image & Helm OCI Chart {#dl-container-helm}

Pull the pre-built image or install the Helm chart directly without cloning the repository:

```bash title="Pull multi-arch container image"
docker pull ghcr.io/lcwseven/jmqx:1.2.0
```

```bash title="Install official Helm chart (OCI)"
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx \
  --version 1.2.0 \
  --namespace jmqx \
  --create-namespace
```

For full values reference, Core/Replicant scaling, and rolling-upgrade settings, see [Kubernetes & Helm](../deployment-and-ops/kubernetes-and-helm.md).

## Build from Source (JDK 25 + Maven Wrapper) {#dl-source}

Build the executable fat JAR locally when customizing JMQX, testing unreleased commits, or developing SPI plugins. The included Maven Wrapper (`./mvnw`) ensures a consistent Maven version:

```bash title="Clone and package jmqx-app.jar"
git clone https://github.com/lcwSeven/jmqx.git && cd jmqx
./mvnw -B -pl jmqx-app -am -DskipTests package
ls -lh jmqx-app/target/jmqx-app.jar
```

Expected artifact location: `jmqx-app/target/jmqx-app.jar`.

## Release Highlights (`v1.2.0`) {#dl-whats-new}

:::note[v1.2.0 · 2027-01-02]
This release focuses on **plugin extensibility, cloud-native packaging, and operational contract completeness**. Full notes live in the [Changelog (English) ↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md), [更新日志（中文）↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md), and the [v1.2.0 release page ↗](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0).

- **SPI Extensibility (`jmqx-spi`)**: zero-runtime-dependency Java 25 contracts discovered via `ServiceLoader` for lifecycle hooks, custom message bridges, and custom SQL rule sinks, keeping a zero-allocation fast path when no hooks are registered.
- **Runnable SPI Plugin Demo**: standalone `examples/spi-plugin-demo` project demonstrating `AuditLifecycleHook` and `ConsoleAlertRuleSinkPlugin`.
- **Official Helm Chart & OCI Distribution**: production-ready chart in `deploy/helm/jmqx` (Core StatefulSet, Replicant Deployment, HPA, PDB, ServiceMonitor, non-root user, graceful drain), published to `oci://ghcr.io/lcwseven/charts/jmqx`.
- **OpenAPI 3.0.3 Contract**: complete REST specification in `docs/openapi.yaml`, browsable interactively in the [REST API Explorer](/api).
- **Performance & Packaging**: JMH hot-path microbenchmarks (`BrokerHotPathBenchmark`), built-in Maven Wrapper (`./mvnw`), and modularized core runtime classes.

Upgrading from `1.0.0`? Review the `1.1.0` upgrade notes in the [Changelog ↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md) first.
:::

## Next Steps {#dl-next}

- Launch the broker and verify health probes in [Installation & Startup](./installation.mdx).
- Connect MQTT 3.1.1 / 5.0 clients using CLI and SDKs in [Connecting Clients & SDK Examples](./connect-clients.mdx).
- Review architecture and core concepts in [Domain Model Overview](../domain-model/overview.md) and [Protocol Support](../introduction/protocol-support.md).
