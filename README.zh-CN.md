# JMQX

[English](README.md) | **简体中文**

> 基于 **Java 25 LTS + Netty 4.2 原生传输（`io_uring` / Epoll / KQueue）** 的高性能分布式 MQTT 3.1.1 & 5.0 Broker，面向海量物联网设备接入、低延迟实时消息分发与云原生弹性扩展。

[![CI](https://github.com/lcwSeven/jmqx/actions/workflows/ci.yml/badge.svg)](https://github.com/lcwSeven/jmqx/actions/workflows/ci.yml)
[![Website](https://img.shields.io/badge/Docs-lcwseven.github.io%2Fjmqx-00b173)](https://lcwseven.github.io/jmqx/?lang=zh-CN)
[![Java](https://img.shields.io/badge/Java-25%20LTS-0284c7)](https://openjdk.org/)
[![Netty](https://img.shields.io/badge/Netty-4.2.22-6d28d9)](https://netty.io/)
[![Release](https://img.shields.io/github/v/release/lcwSeven/jmqx?label=Release)](https://github.com/lcwSeven/jmqx/releases)
[![GHCR](https://img.shields.io/badge/GHCR-ghcr.io%2Flcwseven%2Fjmqx-2496ed?logo=docker&logoColor=white)](https://github.com/lcwSeven/jmqx/pkgs/container/jmqx)
[![License](https://img.shields.io/badge/License-Apache%202.0-blue)](LICENSE)

## 官方网站与完整文档

全部使用指南、部署手册、调优最佳实践与参数表已集中维护在官方文档站（支持深浅主题、全文搜索、代码一键复制与中英文切换）：

- **官方网站**：https://lcwseven.github.io/jmqx/?lang=zh-CN
- **下载**：[GitHub Releases 上的 v1.2.0](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0)（`jmqx-v1.2.0.tar.gz` + `SHA256SUMS.txt`，需 JDK 25）· [安装指南](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#download) · [全部版本](https://github.com/lcwSeven/jmqx/releases)
- **快速开始**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#quickstart
- **功能特性**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#features
- **部署与运维**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#deployment
- **最佳实践**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#best-practices
- **SPI 插件指南**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#spi-plugins（[docs/SPI_GUIDE.md](docs/SPI_GUIDE.md)）
- **Kubernetes 与 Helm**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#kubernetes
- **配置参考**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#config
- **架构设计文档（开发者向）**：[docs/10-architecture-design.md](docs/10-architecture-design.md)
- **REST API 契约（OpenAPI 3.0.3）**：[docs/openapi.yaml](docs/openapi.yaml)
- **压测报告与互通矩阵**：[docs/BENCHMARKS.md](docs/BENCHMARKS.md) · [jmqx-bench/README.md](jmqx-bench/README.md)
- **更新日志**：[CHANGELOG.zh-CN.md](CHANGELOG.zh-CN.md)（中文）· [CHANGELOG.md](CHANGELOG.md)（English，主版本）— 当前版本 **v1.2.0**（新增 `jmqx-spi` 插件体系与示例工程、官方 Helm Chart、OpenAPI 3.0.3、JMH 微基准与完整 CI 门禁）

## 核心特性

- **高吞吐原生网络**：统一提供 MQTT、MQTTS、WebSocket、WSS 四种接入方式，基于操作系统原生网络栈（`io_uring` / Epoll / KQueue），轻松支撑海量长连接与低延迟消息投递。
- **内置消息与会话持久化**：离线消息、持久会话、保留消息、遗嘱消息与规则默认自动落盘到节点本地存储，无需额外搭建外部数据库即可在服务重启后自动恢复。
- **完整支持 MQTT 3.1.1 & 5.0**：支持主题别名（Topic Alias）、接收上限流控（Receive Maximum）、延迟遗嘱（Will Delay）、订阅标识符、No Local、Retain As Published、共享订阅（`$share`）与消息过期。
- **弹性分布式集群**：采用管理节点（Core）与接入节点（Replicant）分离架构，支持静态节点列表与 Kubernetes DNS 自动发现，业务增长时按需横向扩容。
- **SQL 规则引擎与云原生运维**：用 SQL 实时过滤转换设备消息并转发到 Kafka、MySQL/PostgreSQL、Webhook 或 MQTT 主题；内置网页控制台、Prometheus `/metrics`、REST API v2 与平滑升级排水能力。

## 30 秒快速开始

### 预构建 Docker 镜像（最快体验）

```bash
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0
```

### Docker Compose（推荐）

```bash
# 单机启动（本地构建，或直接指定已发布的 JMQX_IMAGE=ghcr.io/lcwseven/jmqx:1.2.0）
docker compose up -d --build

# 同时拉起 Prometheus + Grafana 监控面板（http://127.0.0.1:3000）
docker compose --profile monitoring up -d --build

# 一键拉起 3 Core + 1 Replicant 本地集群（同样支持 --profile monitoring）
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

`linux/amd64` + `linux/arm64` 多架构镜像已发布至 `ghcr.io/lcwseven/jmqx:1.2.0`，后续新版本 tag 也会由发布工作流自动构建推送（可通过 `JMQX_IMAGE=ghcr.io/lcwseven/jmqx:<tag>` 指定镜像）。

镜像以非特权用户 `jmqx`（uid 1000）运行，并自带基于管理端 `/healthz` 的 `HEALTHCHECK`。命名卷会自动获得正确的属主；绑定挂载宿主机目录时需先让其对 uid 1000 可写（`mkdir -p data && sudo chown -R 1000:1000 data`），Kubernetes 卷需设置 `fsGroup: 1000`（清单中已设置）。控制台密码在首次启动时随机生成并在日志中打印一次，可通过 `JMQX_ADMIN_PASSWORD`（Compose）或 `-Djmqx.admin.auth.password`（JAR）自行指定。

### Helm Chart（Kubernetes）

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

Fat jar 只打包 glibc Linux（amd64/aarch64）、macOS 与 Windows 的原生库；为控制体积在 90 MB 左右，不再包含 ppc64le/s390x/riscv64、32 位与 musl（Alpine）版本。

启动后访问控制台 `http://127.0.0.1:18081/admin/`（首次启动会生成随机管理员密码并在日志中打印一次；用 `-Djmqx.admin.auth.password` 可自行指定），探针与指标见 `/healthz`、`/readyz`、`/metrics`。更多部署与调优细节请前往 **[官方文档站](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#deployment)**。

## 仓库目录

- `jmqx-*`：10 个 Maven 模块（`spi` / `common` / `protocol` / `rule` / `plugin` / `cluster` / `core` / `transport` / `bench` / `app`）
- `examples/`：独立开发者示例工程（含 [`spi-plugin-demo`](examples/spi-plugin-demo/README.md)）
- `deploy/`：Kubernetes 清单、官方 Helm Chart（`deploy/helm/jmqx`）、Prometheus `ServiceMonitor` 与 Grafana 大盘
- `website/`：官方网站与文档站源码（由 [.github/workflows/pages.yml](.github/workflows/pages.yml) 自动发布至 GitHub Pages）
- `docs/`：设计文档与开发者向架构说明（见 [docs/README.md](docs/README.md)）

## 参与贡献与安全披露

- **参与贡献**：参见 [CONTRIBUTING.md](CONTRIBUTING.md)（包含 `./mvnw -B test`、Checkstyle、JaCoCo 覆盖率与 PR 规范）。
- **安全漏洞上报**：请勿在公开 Issue 披露，按 [SECURITY.md](SECURITY.md) 通过 GitHub Security Advisories 私密提交。
- **行为准则**：见 [CODE_OF_CONDUCT.md](CODE_OF_CONDUCT.md)。

## 许可证

Apache License 2.0 — 见 [LICENSE](LICENSE)。
