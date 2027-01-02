---
sidebar_position: 1
title: "下载与获取"
description: "获取 JMQX v1.2.0 预编译发行包、多架构 GHCR 容器镜像、官方 Helm OCI Chart，或基于 JDK 25 LTS 从源码构建。"
---

通过 GitHub Releases 预编译发行包、多架构容器镜像、官方 Helm OCI Chart 或本地源码构建获取 JMQX `v1.2.0`。本页帮助你按运行环境选择合适制品、校验文件完整性并了解解压目录结构。

:::tip[推荐起步路径]
如果想在两分钟内免安装 JDK 体验 JMQX，直接拉取预构建容器镜像（`ghcr.io/lcwseven/jmqx:1.2.0`）。对于物理机/虚拟机部署或需要自定义 JVM 参数的场景，推荐使用发行包（`jmqx-v1.2.0.tar.gz`）搭配 OpenJDK / Temurin **25 LTS**。
:::

## 分发制品一览（`v1.2.0`） {#dl-artifacts}

仓库每推送 `v*` 标签，CI 流水线会自动构建并同步发布发行包、多架构镜像与 Helm Chart OCI 制品：

| 制品 | 地址 / 标识 | 体积 / 架构 | 适用场景 |
| --- | --- | --- | --- |
| 预编译发行包 | `jmqx-v1.2.0.tar.gz`（[GitHub Releases ↗](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0)） | 约 90 MB（含可执行 JAR + 配置 + 部署清单） | Linux/macOS/Windows 裸机、systemd、自定义 JVM 参数 |
| 校验文件 | `SHA256SUMS.txt`（随发行包一同发布） | SHA-256 摘要清单 | 解压前校验文件完整性 |
| 容器镜像 | `ghcr.io/lcwseven/jmqx:1.2.0` | `linux/amd64` 与 `linux/arm64` | 本地快速评估、Docker Compose、容器编排 |
| Helm Chart（OCI） | `oci://ghcr.io/lcwseven/charts/jmqx`（`--version 1.2.0`） | Helm v3 Chart（Core + Replicant） | 生产级 Kubernetes 集群部署 |
| 源码仓库 | `https://github.com/lcwSeven/jmqx.git` | 多模块 Maven 工程（内置 `./mvnw`） | 二次定制、SPI 插件开发、体验最新 `master` |

## 平台与运行时支持矩阵 {#dl-matrix}

| 项目 | 支持范围 | 说明 |
| --- | --- | --- |
| 当前版本 | `1.2.0` | 基于 Java 25 LTS 与 Netty 4.2.22；上一版本 `1.1.0` |
| JDK 运行时 | OpenJDK / Temurin **25 LTS** | 直接运行 `jmqx-app.jar` 时必需；使用 Docker 时无需本地 JDK |
| 容器运行时 | Docker 24+ / containerd | 多架构镜像默认以非特权用户 `jmqx`（uid `1000`）运行 |
| Linux（`x86_64` / `arm64`） | 仅支持 **glibc** 发行版 | 自动启用原生网络传输（`io_uring` / Epoll）。**不支持 Alpine Linux（musl）** |
| macOS（`arm64` / `x86_64`） | 支持 | 自动启用 KQueue 原生传输 |
| Windows（`x86_64`） | 支持 | 搭配 JDK 25 通过标准 NIO 传输运行 |
| Kubernetes | `1.24+`（Helm v3） | StatefulSet、HPA 与 PDB 配置详见 [Kubernetes 与 Helm](../deployment-and-ops/kubernetes-and-helm.md) |

:::warning[不支持 Alpine / musl 容器]
发行包与官方镜像内含基于 **glibc** 编译的原生库（RocksDB JNI 与 Netty 原生传输层）。请**不要**将 `jmqx-app.jar` 重新打包进 Alpine（`musl`）基础镜像，而应选用 glibc 基础的 JRE 25 镜像（例如 `eclipse-temurin:25-jre`）。
:::

## 下载并校验发行包 {#dl-releases}

下载后请务必使用 `SHA256SUMS.txt` 校验摘要，避免因下载截断或文件损坏导致启动异常：

```bash title="下载、校验 SHA-256 并解压（Linux / macOS）"
TAG=v1.2.0
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/${TAG}/jmqx-${TAG}.tar.gz"
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/${TAG}/SHA256SUMS.txt"

# 校验完整性（Linux）
sha256sum -c SHA256SUMS.txt
# macOS 请使用：
# shasum -a 256 -c SHA256SUMS.txt

# 解压发行包
tar -xzf "jmqx-${TAG}.tar.gz" && cd "jmqx-${TAG}"
```

预期校验输出：

```text
jmqx-v1.2.0.tar.gz: OK
```

### 解压目录结构 {#dl-layout}

```text
jmqx-v1.2.0/
├── jmqx-app.jar           # 可执行 Broker 主程序（内嵌管理控制台）
├── config/                # 默认 YAML 配置模板
│   ├── admin.yaml         # 控制台监听、会话/登录策略与 RocksDB 管理状态库
│   ├── broker.yaml        # MQTT TCP/MQTTS/WS/WSS 监听器、TLS 与限流
│   ├── cluster.yaml       # Core / Replicant 拓扑与 Raft 参数
│   ├── retained.yaml      # 保留消息持久化与容量上限
│   ├── rules.yaml         # 声明式 SQL 规则引擎定义
│   ├── security-acl.yaml  # ACL 链、defaultAllow 及 File/Redis/HTTP 后端
│   ├── security-auth.yaml # Auth 链与内置库/Redis/JDBC/HTTP 后端
│   ├── bridge.yaml        # Kafka、RocketMQ 与 MySQL 桥接配置
│   └── shared.yaml        # 共享订阅负载均衡参数
├── deploy/                # Docker Compose、K8s 清单、Helm Chart 与 Grafana 仪表盘
├── README.md
└── LICENSE
```

:::note[默认配置覆盖规则]
启动时 JMQX 会从 JAR 类路径加载内置默认配置，并合并外部覆盖文件（例如 `-Djmqx.rules.file=/path/to/rules.yaml`）。建议复制并编辑 `config/` 下的模板文件，不要直接改动 JAR 包内容。
:::

## 容器镜像与 Helm OCI Chart {#dl-container-helm}

无需克隆仓库，直接拉取镜像或安装官方 Helm Chart：

```bash title="拉取多架构容器镜像"
docker pull ghcr.io/lcwseven/jmqx:1.2.0
```

```bash title="安装官方 Helm Chart（OCI）"
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx \
  --version 1.2.0 \
  --namespace jmqx \
  --create-namespace
```

完整 Values 说明、Core/Replicant 扩缩容与零停机滚动升级请参考 [Kubernetes 与 Helm](../deployment-and-ops/kubernetes-and-helm.md)。

## 从源码构建（JDK 25 + Maven Wrapper） {#dl-source}

当你需要定制功能、验证未发布提交或开发 SPI 插件时，可使用内置的 Maven Wrapper（`./mvnw`）保持构建工具版本一致：

```bash title="克隆仓库并打包 jmqx-app.jar"
git clone https://github.com/lcwSeven/jmqx.git && cd jmqx
./mvnw -B -pl jmqx-app -am -DskipTests package
ls -lh jmqx-app/target/jmqx-app.jar
```

构建产物位于：`jmqx-app/target/jmqx-app.jar`。

## `v1.2.0` 发布亮点 {#dl-whats-new}

:::note[v1.2.0 · 2027-01-02]
本版本聚焦**插件扩展生态、云原生交付与运维接口契约完善**。完整变更记录见 [更新日志（中文）↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md)、[Changelog (English) ↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md) 以及 [v1.2.0 Release 页面 ↗](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0)。

- **SPI 扩展框架（`jmqx-spi`）**：零运行时依赖的 Java 25 扩展契约，支持通过 `ServiceLoader` 注册生命周期钩子、自定义消息桥接与自定义规则 Sink，无钩子时热路径保持零分配。
- **可运行 SPI 插件示例**：提供独立工程 `examples/spi-plugin-demo`，演示 `AuditLifecycleHook` 与 `ConsoleAlertRuleSinkPlugin`。
- **官方 Helm Chart & OCI 分发**：新增 `deploy/helm/jmqx`（Core StatefulSet、Replicant Deployment、HPA、PDB、ServiceMonitor、非特权用户与优雅排水），自动推送至 `oci://ghcr.io/lcwseven/charts/jmqx`。
- **OpenAPI 3.0.3 契约**：完整 REST 规范维护在 `docs/openapi.yaml`，可在 [REST API Explorer](/api) 中交互式浏览。
- **性能基准与工程打包**：提供 JMH 热点路径微基准（`BrokerHotPathBenchmark`）、内置 Maven Wrapper（`./mvnw`），并对核心运行时类完成模块化拆分。

**从 `1.0.0` 升级**：请先阅读[更新日志 ↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md)中 `1.1.0` 节的升级说明。
:::

## 下一步 {#dl-next}

- 前往 [安装与启动](./installation.mdx) 启动节点并完成健康检查。
- 在 [客户端接入与 SDK 示例](./connect-clients.mdx) 中连接 MQTT 3.1.1 / 5.0 客户端。
- 在 [领域模型概览](../domain-model/overview.md) 与 [协议支持](../introduction/protocol-support.md) 中了解架构设计与协议能力。
