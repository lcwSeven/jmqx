<div align="center">

<img src="website/assets/logo.svg" alt="JMQX" width="76" />

<h1>JMQX</h1>

<p><strong>面向 Java 与云原生团队的分布式 MQTT 3.1.1 &amp; 5.0 Broker（Java 25 LTS + Netty 4.2 原生传输）</strong><br />
低延迟原生网络 · 零外部依赖持久化 · Multi-Raft 存算分离集群 · SQL 规则引擎 / 控制台 / SPI 一体化</p>

<p>
  <a href="README.md">English</a> | <strong>简体中文</strong>
</p>

<p>
  <a href="https://lcwseven.github.io/jmqx/?lang=zh-CN">官方网站</a> ·
  <a href="https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN">文档中心</a> ·
  <a href="docs/BENCHMARKS.md">压测报告</a> ·
  <a href="https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#download">下载安装</a> ·
  <a href="https://github.com/lcwSeven/jmqx/releases">版本发布</a>
</p>

<p>
  <a href="https://github.com/lcwSeven/jmqx/actions/workflows/ci.yml"><img src="https://github.com/lcwSeven/jmqx/actions/workflows/ci.yml/badge.svg" alt="CI" /></a>
  <a href="https://github.com/lcwSeven/jmqx/actions/workflows/codeql.yml"><img src="https://github.com/lcwSeven/jmqx/actions/workflows/codeql.yml/badge.svg" alt="CodeQL" /></a>
  <a href="https://lcwseven.github.io/jmqx/?lang=zh-CN"><img src="https://img.shields.io/badge/Docs-lcwseven.github.io%2Fjmqx-00b173" alt="官方文档站" /></a>
  <a href="https://openjdk.org/"><img src="https://img.shields.io/badge/Java-25%20LTS-0284c7" alt="Java 25 LTS" /></a>
  <a href="https://netty.io/"><img src="https://img.shields.io/badge/Netty-4.2.22-6d28d9" alt="Netty 4.2.22" /></a>
  <a href="https://github.com/lcwSeven/jmqx/releases"><img src="https://img.shields.io/github/v/release/lcwSeven/jmqx?label=Release" alt="Release" /></a>
  <a href="https://github.com/lcwSeven/jmqx/pkgs/container/jmqx"><img src="https://img.shields.io/badge/GHCR-ghcr.io%2Flcwseven%2Fjmqx-2496ed?logo=docker&amp;logoColor=white" alt="GHCR" /></a>
  <a href="LICENSE"><img src="https://img.shields.io/badge/License-Apache%202.0-blue" alt="License" /></a>
</p>

</div>

---

## 为什么选择 JMQX？

许多消息中间件要求 Java 团队在“高性能”和“可维护性”之间做取舍。JMQX 同时给你两者：

- **纯 Java 25 现代高性能栈**：基于 **Java 25 LTS**（ZGC 低停顿、Compact Object Headers 降内存、虚拟线程隔离阻塞 I/O）与 **Netty 4.2 原生传输**（`io_uring` / Epoll / KQueue），对 Java 团队零语言门槛，排查问题与二次开发直接使用熟悉的 JVM 工具链。
- **零外部依赖的内嵌持久化**：QoS 1/2 在途消息、离线消息队列、持久会话、保留消息、遗嘱、SQL 规则与控制台状态默认统一自动落盘，无需预先部署外部数据库即可在重启后无损恢复；支持 `strict` / `balanced`（默认）/ `memory_first` 三档落盘策略。
- **存算分离的云原生集群**：**Core 节点**（Multi-Raft 元数据复制 + 压缩快照与日志截断）与 **Replicant 接入节点**解耦，支持静态配置与 Kubernetes DNS 自动发现、官方 Helm Chart、`/healthz` `/readyz` `/metrics` 探针与优雅排水（Graceful Drain）。
- **一体化物联网中台 + 零依赖 SPI**：统一提供 **MQTT / MQTTS / WebSocket / WSS** 接入、SQL 规则引擎与异步微批输出（**Kafka、PostgreSQL、MySQL、Webhook、MQTT 重发布**）、链式 Auth/ACL（内置库/文件/HTTP/Redis/MySQL/PostgreSQL）、内置 Web 控制台（含**实时日志追踪**）、OpenAPI 3.0.3 REST API v2、Grafana 大盘，以及基于 `ServiceLoader` 的零运行时依赖 `jmqx-spi` 插件体系。

## 架构总览

```mermaid
flowchart LR
    Clients["物联网设备与业务端<br/>(MQTT / MQTTS / WS / WSS)"]
    Rep["Replicant 接入节点<br/>(海量连接与消息路由)"]
    Core["Core 管理节点<br/>(Multi-Raft 状态与压缩快照)"]
    Store["内置持久化存储<br/>(会话 / 离线队列 / Retained / 遗嘱 / 规则)"]
    Rules["SQL 规则引擎与数据桥接<br/>(Kafka / PostgreSQL / MySQL / Webhook / SPI)"]
    Ops["Web 控制台与可观测性<br/>(实时日志追踪 / REST API v2 / Prometheus & Grafana)"]

    Clients --> Rep
    Rep <--> Core
    Core --- Store
    Rep --> Rules
    Core --> Rules
    Core --- Ops
    Rep --- Ops
```

## 实测性能与互通验证

以下单机基线由 [`scripts/bench/run-reproducible-bench.sh`](scripts/bench/run-reproducible-bench.sh) 在 **Apple M3（8 核，16 GiB 内存）** 本机回环实测得出（`JDK 26.0.1`、`-XX:+UseZGC -XX:+UseCompactObjectHeaders`、`durability=balanced`）。完整测试方法、分位延迟与环境说明见 **[docs/BENCHMARKS.md](docs/BENCHMARKS.md)**。

| 场景 | 实测吞吐 | 延迟（P99） | 内存 / 错误 |
| :--- | ---: | ---: | :--- |
| **10,000 空闲长连接爬坡** | 10,000 在线 | — | `354.0 MiB` RSS（约 `36.2 KiB/连接`）· 0 错误 |
| **QoS 0 1:1 精确订阅（500 客户端，128 B）** | `47,815.7 pub/s` · `46,157.1 recv/s` | `20.98 ms` | 0 发布失败 · 0 错误 |
| **QoS 1 持久化 `balanced`（500 客户端，128 B）** | `14,907.4 pub/s` · `14,823.2 recv/s` | `11.92 ms` | 0 发布失败 · 0 错误 |
| **QoS 0 1:20 扇出（20 通配符订阅者，128 B）** | `49,692.0 recv/s` | `11.23 ms` | 精确 `20.0×` 投递 · 0 错误 |
| **JMH `topicMatcherExact`（Fork 独立进程）** | `159.7 ops/μs` | — | 已接入 `bench.yml` 回归门禁 |

```bash
# 一键复现端到端压测 + Fork JMH 微基准
./scripts/bench/run-reproducible-bench.sh
```

**CI 持续验证的第三方互通与真实容器集成**：Eclipse Paho MQTT v3 & v5（TCP/WS）· MQTT.js 5.x（TCP/WS）· Mosquitto CLI（v3.1.1/v5.0）· Testcontainers（**Redis**、**PostgreSQL**、**Apache Kafka**），全部在 [`.github/workflows/ci.yml`](.github/workflows/ci.yml) 强制执行。

## 30 秒快速开始

### Docker（最快体验）

```bash
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0
```

### Docker Compose

```bash
# 单机启动（本地构建，或指定 JMQX_IMAGE=ghcr.io/lcwseven/jmqx:1.2.0）
docker compose up -d --build

# 单机 + Prometheus + Grafana 监控大盘（http://127.0.0.1:3000）
docker compose --profile monitoring up -d --build

# 一键拉起 3 Core + 1 Replicant 本地集群（同样支持 --profile monitoring）
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

多架构镜像（`linux/amd64`、`linux/arm64`）默认以非特权用户 `jmqx`（`uid 1000`）运行并内置 `/healthz` `HEALTHCHECK`。若绑定挂载宿主机目录，请先执行 `mkdir -p data && sudo chown -R 1000:1000 data`（Kubernetes 清单已自动配置 `fsGroup: 1000`）。

### Kubernetes（Helm Chart）

```bash
# 从 GHCR OCI 仓库直接安装
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx --create-namespace

# 或使用本地仓库目录安装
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

> **启动后访问**：浏览器打开 `http://127.0.0.1:18081/admin/`（首次启动会生成随机管理员密码并在日志中打印一次；可通过 `JMQX_ADMIN_PASSWORD` 或 `-Djmqx.admin.auth.password` 自定义）。探针与指标接口位于 `/healthz`、`/readyz` 与 `/metrics`。

## 文档与资源

| 主题 | 入口 |
| :--- | :--- |
| **快速开始与下载** | [快速开始](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#quickstart) · [下载 v1.2.0](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0) · [安装指南](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#download) |
| **功能特性与配置** | [功能特性](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#features) · [配置参考](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#config) |
| **部署运维与云原生** | [部署与运维](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#deployment) · [Kubernetes 与 Helm](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#kubernetes) · [最佳实践](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#best-practices) |
| **插件扩展（`jmqx-spi`）** | [官网 SPI 指南](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#spi-plugins) · [docs/SPI_GUIDE.md](docs/SPI_GUIDE.md) · [examples/spi-plugin-demo](examples/spi-plugin-demo/README.md) |
| **压测与接口契约** | [docs/BENCHMARKS.md](docs/BENCHMARKS.md) · [jmqx-bench/README.md](jmqx-bench/README.md) · [OpenAPI 3.0.3](docs/openapi.yaml) |
| **开发者与版本记录** | [架构设计文档](docs/10-architecture-design.md) · [代码规范](docs/CODE_STYLE.md) · [CHANGELOG.zh-CN.md](CHANGELOG.zh-CN.md)（[English](CHANGELOG.md)） |

## 仓库目录

- `jmqx-*` — 10 个 Maven 模块：`spi`、`common`、`protocol`、`rule`、`plugin`、`cluster`、`core`、`transport`、`bench`、`app`
- `examples/` — 独立开发者示例工程（含 [`spi-plugin-demo`](examples/spi-plugin-demo/README.md)）
- `deploy/` — 官方 Helm Chart（`deploy/helm/jmqx`）、Kubernetes 清单、Compose 编排、Prometheus `ServiceMonitor` 与 Grafana 大盘
- `scripts/` — 可复现压测脚本（`scripts/bench/`）、MQTT.js 与 Mosquitto 互通测试（`scripts/interop/`）、本地多节点集群脚本（`scripts/local-cluster/`）
- `website/` — 官方中英文网站与文档站源码（自动发布至 GitHub Pages）
- `docs/` — 架构设计、压测报告、SPI 开发指南、OpenAPI 3.0.3 规范与文档目录（[docs/README.md](docs/README.md)）

## 参与贡献、安全与许可证

- **参与贡献**：参见 [CONTRIBUTING.md](CONTRIBUTING.md)（包含 `./mvnw -B test`、Spotless、Checkstyle、JaCoCo 覆盖率门禁与 PR 规范）。
- **安全漏洞上报**：请按 [SECURITY.md](SECURITY.md) 通过 GitHub Security Advisories 私密提交，勿在公开 Issue 披露。
- **行为准则**：见 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。
- **许可证**：基于 [Apache License 2.0](LICENSE) 开源。
