---
sidebar_position: 1
title: "下载与获取"
description: "提供 JMQX 预编译发行包（GitHub Releases）、Docker 镜像构建、源码打包以及 Kubernetes 部署清单等多种获取方式，按你的运行环境选择即可。"
---

提供 JMQX 预编译发行包（GitHub Releases）、Docker 镜像构建、源码打包以及 Kubernetes 部署清单等多种获取方式，按你的运行环境选择即可。

## 下载最新版本 {#dl-download}

发行包、多架构容器镜像（`linux/amd64` / `linux/arm64`）与 Helm Chart OCI 制品均由仓库的自动发版流水线构建并发布：每当推送 `v*` 标签（如 `v1.2.0`），GitHub Actions 会自动运行测试、打包并推送全部制品。

## 版本与平台支持 {#dl-matrix}

| 项目 | 支持范围 | 说明 |
| --- | --- | --- |
| 当前版本 | `1.2.0` | SPI 扩展框架、官方 Helm Chart、OpenAPI 3.0.3 与 JMH 微基准版本（Java 25 LTS / Netty 4.2.22）；上一版本 `1.1.0` |
| 发行包 | `jmqx-v1.2.0.tar.gz`（约 90 MB） | 含可执行 `jmqx-app.jar`、默认配置模板、部署清单与 README；附 `SHA256SUMS.txt` |
| 操作系统 | Linux (`x86_64` / `arm64`)、macOS (`arm64` / `x86_64`)、Windows (`x86_64`) | Linux 自动启用原生网络加速（`io_uring` / Epoll），macOS 启用 KQueue。发行包只含 glibc Linux 的原生库，**不支持 Alpine（musl）** |
| 运行时要求 | OpenJDK / Temurin **25 LTS** 或 Docker 24+ | 直接运行 JAR 时需预装 Java 25；使用 Docker 则无需本地 JDK |
| Kubernetes | 1.24+（含 Helm v3 / HPA / StatefulSet） | 提供官方 Helm Chart（`deploy/helm/jmqx` 及 GHCR OCI）与原始清单（`deploy/k8s/`） |

## 1.2.0 更新内容 {#dl-whats-new}

:::note[v1.2.0 · 2027-01-02]
本版本聚焦**插件扩展生态、云原生交付与工程质量体系**。完整条目见 [更新日志（中文）↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md) / [Changelog (English) ↗](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md)，发布说明见 [v1.2.0 Release 页面 ↗](https://github.com/lcwSeven/jmqx/releases/tag/v1.2.0)。要点：

- **SPI 扩展框架（`jmqx-spi`）**：零运行时依赖 Java 25 扩展契约，支持通过 `ServiceLoader` 注册生命周期钩子、自定义消息桥接与自定义规则 Sink，无钩子时热路径零分配。
- **可运行 SPI 示例工程**：新增 `examples/spi-plugin-demo` 独立示例项目，演示 `AuditLifecycleHook` 与 `ConsoleAlertRuleSinkPlugin` 的开发、测试与挂载运行。
- **官方 Helm Chart & OCI 发布**：新增 `deploy/helm/jmqx`（Core StatefulSet、Replicant Deployment、HPA/PDB/ServiceMonitor、非特权用户与优雅排水），发布时自动推送到 `oci://ghcr.io/lcwseven/charts/jmqx`。
- **OpenAPI 3.0.3 与 JMH 微基准**：新增 `docs/openapi.yaml` 接口契约与 `BrokerHotPathBenchmark` 关键路径微基准。
- **代码规范与质量门禁**：内置 Maven Wrapper（`./mvnw`）、Spotless、Checkstyle、JaCoCo、CodeQL；拆分核心大类并建立完整的单元、集成与第三方协议互通测试。

**从 1.0.0 升级**：请先阅读[更新日志](https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md)中 `1.1.0` 节的“升级提示”。
:::

## 预编译发行包（GitHub Releases） {#dl-releases}

通过页面顶部的下载按钮，或 [GitHub Releases 页面 ↗](https://github.com/lcwSeven/jmqx/releases) 获取对应版本的压缩包（`jmqx-v1.2.0.tar.gz`）与校验文件（`SHA256SUMS.txt`），然后校验并启动：

```bash title="下载校验并启动（Linux / macOS）"
# 1. 下载发行包与校验文件（替换版本号为最新 Release）
TAG=v1.2.0
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/${TAG}/jmqx-${TAG}.tar.gz"
curl -LO "https://github.com/lcwSeven/jmqx/releases/download/${TAG}/SHA256SUMS.txt"

# 2. 校验完整性并解压
sha256sum -c SHA256SUMS.txt   # macOS 可用: shasum -a 256 -c SHA256SUMS.txt
tar -xzf "jmqx-${TAG}.tar.gz" && cd "jmqx-${TAG}"

# 3. 启动 JMQX（含网页控制台 :18081/admin/）
java -Xms2g -Xmx2g -XX:+UseZGC -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -jar jmqx-app.jar
```

压缩包内包含：`jmqx-app.jar`（可执行主程序）、`config/`（全套默认 YAML 配置模板）、`deploy/`（Kubernetes 与监控大盘清单）、`README.md` 与 `LICENSE`。首次启动会在日志中以 WARN 级别打印随机生成的管理员密码（仅一次）。

## Docker 与 Docker Compose {#dl-docker}

无需安装 JDK 或 Maven，直接拉取 GHCR 预构建的多架构镜像（`linux/amd64` & `linux/arm64`）：

```bash title="拉取并启动预构建镜像"
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0
docker logs jmqx | grep -i password
```

也可以直接使用仓库内置的 Docker Compose 编排（含监控大盘与本地集群）：

```bash title="Docker Compose 编排"
git clone https://github.com/lcwSeven/jmqx.git && cd jmqx
# 单机 + Prometheus (:9090) + Grafana (:3000)
docker compose --profile monitoring up -d --build
# 或一键启动本地 3 Core + 1 Replicant 集群
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

:::note[镜像以非特权用户运行]
镜像内的进程属于用户 `jmqx`（uid 1000），并自带基于 `/healthz` 的 `HEALTHCHECK`。像上面这样使用**命名卷**会自动获得正确的属主；若绑定宿主机目录（`-v $(pwd)/data:/opt/jmqx/data`），请先执行 `mkdir -p data && sudo chown -R 1000:1000 data`。
:::

## 从源码构建（JDK 25 + Maven） {#dl-source}

需要定制功能或体验最新 `master` 分支时，可直接本地编译打包：

```bash
git clone https://github.com/lcwSeven/jmqx.git && cd jmqx
./mvnw -B -pl jmqx-app -am -DskipTests package
ls -lh jmqx-app/target/jmqx-app.jar
```

## Kubernetes 与 Helm Chart {#dl-k8s}

推荐通过官方 Helm Chart 一键安装，也可直接使用 [deploy/k8s/ ↗](https://github.com/lcwSeven/jmqx/tree/master/deploy/k8s) 原始清单：

```bash
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx --create-namespace
```

获取完成后，继续阅读 [安装与快速启动 →](/docs/quick-start/installation) 完成健康检查与首个客户端接入。
