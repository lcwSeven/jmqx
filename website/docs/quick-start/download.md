---
sidebar_position: 1
title: "Download JMQX"
description: "Get JMQX via pre-built GitHub Release archives, Docker images, source builds (JDK 25 + Maven), or Kubernetes deployment manifests."
---

Get JMQX via pre-built GitHub Release archives, Docker images, source builds (JDK 25 + Maven), or Kubernetes deployment manifests.

## Download the Latest Release {#dl-download}

Release archives, multi-arch container images (`linux/amd64` / `linux/arm64`), and Helm Chart OCI artifacts are built and published automatically whenever a `v*` tag (such as `v1.2.0`) is pushed.

## Version & Platform Support {#dl-matrix}

| Item | Supported | Notes |
| --- | --- | --- |
| Current Version | `1.2.0` | SPI extensibility, official Helm chart, OpenAPI 3.0.3, and JMH benchmarks (Java 25 LTS / Netty 4.2.22); previous release `1.1.0` |
| Release Archive | `jmqx-v1.2.0.tar.gz` (about 90 MB) | Executable `jmqx-app.jar`, default configuration templates, deployment manifests and README; ships with `SHA256SUMS.txt` |
| Operating Systems | Linux (`x86_64` / `arm64`), macOS (`arm64` / `x86_64`), Windows (`x86_64`) | Native networking enabled automatically (`io_uring` / Epoll on Linux, KQueue on macOS). The archive carries native libraries for glibc Linux only: **Alpine (musl) is not supported** |
| Runtime Requirement | OpenJDK / Temurin **25 LTS** or Docker 24+ | Install Java 25 to run the JAR directly; no local JDK needed with Docker |
| Kubernetes | 1.24+ (Helm v3 / StatefulSet / HPA) | Official Helm chart (`deploy/helm/jmqx` & GHCR OCI) plus raw manifests under `deploy/k8s/` |

## What's New in 1.2.0 {#dl-whats-new}

:::note[v1.2.0 · 2027-01-02]
This release focuses on **plugin extensibility, cloud-native packaging, and engineering quality gates**. Full details are in the [Changelog (English) ↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md) / [更新日志（中文）↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md), and on the [v1.2.0 release page ↗](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0). Highlights:

- **SPI Extensibility (`jmqx-spi`)**: zero-runtime-dependency Java 25 contracts discovered via `ServiceLoader` for lifecycle hooks, custom bridges, and custom rule sinks, with zero-allocation fast path when no hooks are registered.
- **Runnable SPI Example**: standalone `examples/spi-plugin-demo` project implementing `AuditLifecycleHook` and `ConsoleAlertRuleSinkPlugin` with unit tests and CI checks.
- **Official Helm Chart & OCI**: production-ready chart in `deploy/helm/jmqx` (Core StatefulSet, Replicant Deployment, HPA/PDB/ServiceMonitor, non-root user, graceful drain), published to `oci://ghcr.io/lcwseven/charts/jmqx`.
- **OpenAPI 3.0.3 & JMH Benchmarks**: full REST contract in `docs/openapi.yaml` and hot-path microbenchmarks in `BrokerHotPathBenchmark`.
- **Code Quality & Quality Gates**: Maven Wrapper (`./mvnw`), Spotless, Checkstyle, JaCoCo, CodeQL, modularized core classes, and automated unit, integration, and interoperability tests.

**Upgrading from 1.0.0**: review the upgrade notes in the `1.1.0` section of the [Changelog](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md) first.
:::

## Pre-built Packages (GitHub Releases) {#dl-releases}

Get the release archive (`jmqx-v1.2.0.tar.gz`) and checksum file (`SHA256SUMS.txt`) through the download buttons at the top of this page or from [GitHub Releases ↗](https://github.com/lcwSeven/jmqx/releases), then verify and start:

```bash title="Download, verify & run (Linux / macOS)"
# 1. Download archive and checksum (replace TAG with the latest release)
TAG=v1.2.0
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/${TAG}/jmqx-${TAG}.tar.gz"
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/${TAG}/SHA256SUMS.txt"

# 2. Verify integrity and extract
sha256sum -c SHA256SUMS.txt   # On macOS: shasum -a 256 -c SHA256SUMS.txt
tar -xzf "jmqx-${TAG}.tar.gz" && cd "jmqx-${TAG}"

# 3. Start JMQX (includes web console at :18081/admin/)
java -Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -jar jmqx-app.jar
```

Each archive includes `jmqx-app.jar` (executable server), `config/` (default YAML configuration templates), `deploy/` (Kubernetes and monitoring manifests), `README.md`, and `LICENSE`. On first start a random admin password is generated and printed once in the log at WARN level.

## Docker & Docker Compose {#dl-docker}

Skip local JDK/Maven setup by pulling the pre-built multi-architecture image (`linux/amd64` & `linux/arm64`) directly from GHCR:

```bash title="Pull & run pre-built GHCR image"
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0
docker logs jmqx | grep -i password
```

Or launch the full Compose stacks (standalone, monitoring, or 3 Core + 1 Replicant cluster) from the repository:

```bash title="Docker Compose stacks"
git clone https://github.com/lcwSeven/jmqx.git && cd jmqx
# Standalone + Prometheus (:9090) + Grafana (:3000)
docker compose --profile monitoring up -d --build
# Or local 3 Core + 1 Replicant cluster
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

:::note[The image runs as an unprivileged user]
The process in the container runs as `jmqx` (uid 1000) and the image ships a `HEALTHCHECK` against `/healthz`. A **named volume** as above gets the right ownership automatically; if you bind-mount a host directory (`-v $(pwd)/data:/opt/jmqx/data`), run `mkdir -p data && sudo chown -R 1000:1000 data` first.
:::

## Build from Source (JDK 25 + Maven) {#dl-source}

To customize JMQX or try the latest `master` branch, package the standalone JAR locally:

```bash
git clone https://github.com/lcwSeven/jmqx.git && cd jmqx
./mvnw -B -pl jmqx-app -am -DskipTests package
ls -lh jmqx-app/target/jmqx-app.jar
```

## Kubernetes & Helm Chart {#dl-k8s}

Install via the official Helm chart or apply the raw manifests under [deploy/k8s/ ↗](https://github.com/lcwSeven/jmqx/tree/master/deploy/k8s):

```bash
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx --create-namespace
```

Once downloaded, continue to [Installation & Quick Start →](/docs/quick-start/installation) to verify health probes and connect your first MQTT client.
