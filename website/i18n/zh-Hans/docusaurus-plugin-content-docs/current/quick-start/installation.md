---
sidebar_position: 2
title: "安装与快速启动"
description: "本节介绍 JMQX 的环境要求、默认端口、四种启动方式（Docker、Docker Compose、Fat JAR 与开发态），以及首次启动后的健康探针与控制台验证步骤。"
---

本节介绍 JMQX 的环境要求、默认端口、四种启动方式（Docker、Docker Compose、Fat JAR 与开发态），以及首次启动后的健康探针与控制台验证步骤。

## 系统要求与默认端口 {#qs-requirements}

| 项目 | 要求 / 推荐值 | 说明 |
| --- | --- | --- |
| Java 运行时 | **Java 25+ LTS** | 通过 Docker 运行时无需在宿主机单独安装 |
| 容器环境 | Docker 24+ / Compose v2 | 快速体验与容器化部署推荐 |
| 构建工具 | Maven 3.9+ | 仅在从源码编译打包时需要 |
| 操作系统 | Linux / macOS / Windows | 生产环境推荐 Linux（x86_64 或 arm64） |
| 内存与磁盘 | 2 GB+ 内存 / 本地 SSD | 用于承载并发连接、持久化会话与离线消息 |

| 端口 | 协议 / 用途 | 默认状态 | 说明 |
| --- | --- | --- | --- |
| `1883` | MQTT over TCP | 启用 | 支持 MQTT 3.1.1 与 5.0 |
| `8883` | MQTTS (TLS) | 关闭 | 配置 TLS 证书与私钥后开启 |
| `8083` | WebSocket | 启用 | 默认路径 `/mqtt` |
| `8084` | WSS (TLS) | 关闭 | 默认路径 `/mqtt`，与 MQTTS 共用证书 |
| `18081` | 管理控制台与 HTTP API | 启用 | 含 Web 控制台、REST API v2、健康探针与 Prometheus `/metrics` |

## 方式一：Docker 一键体验 {#qs-docker}

直接拉取 GHCR 预构建多架构镜像（基于 Eclipse Temurin 25，默认已开启低停顿 ZGC 与紧凑对象头参数）：

```bash
docker run -d --name jmqx \
  -p 1883:1883 -p 8083:8083 -p 18081:18081 \
  -v jmqx-data:/opt/jmqx/data \
  ghcr.io/lcwseven/jmqx:1.2.0

# 查看首次启动随机生成的管理员密码（仅打印一次）
docker logs jmqx | grep -i password
```

控制台默认只监听回环地址，镜像的默认 `JMQX_JAVA_OPTS` 已包含 `-Djmqx.admin.panel.host=0.0.0.0`；若自行覆盖该环境变量，请记得保留该参数。

## 方式二：Docker Compose（监控面板与本地集群） {#qs-compose}

仓库提供单机、Prometheus/Grafana 监控以及 3 Core + 1 Replicant 本地集群编排文件（镜像以 uid 1000 运行，绑定宿主机目录前先执行 `mkdir -p data && sudo chown -R 1000:1000 data`）：

```bash
git clone https://github.com/lcwSeven/jmqx.git && cd jmqx

# 单机模式
docker compose up -d --build

# 单机 + Prometheus (:9090) + 预置 Grafana 大盘 (:3000)
docker compose --profile monitoring up -d --build

# 本地 3 Core + 1 Replicant 集群
docker compose -f deploy/docker/docker-compose.cluster.yml up -d --build
```

## 方式三：JDK 25 编译并运行 Fat JAR {#qs-jar}

默认启动时，持久化会话、离线消息、保留消息与规则配置会自动保存在本地 `data/` 目录中，无需额外安装数据库：

```bash
# 1. 运行全量编译与单元测试
./mvnw -B clean test

# 2. 打包可执行 Fat JAR（产物位于 jmqx-app/target/jmqx-app.jar）
./mvnw -B -pl jmqx-app -am -DskipTests package

# 3. 使用推荐 JVM 参数启动
java \
  -Xms2g -Xmx2g \
  -XX:+UseZGC \
  -XX:+UseCompactObjectHeaders \
  --add-opens=java.base/java.util=ALL-UNNAMED \
  --add-opens=java.base/java.lang=ALL-UNNAMED \
  -Djmqx.broker.host=0.0.0.0 \
  -Djmqx.storage.durability=balanced \
  -jar jmqx-app/target/jmqx-app.jar
```

## 方式四：开发态快速启动 {#qs-dev}

仓库已在 `.mvn/jvm.config` 中预设好必要的 JDK 模块参数，本地调试可直接运行：

```bash
./mvnw -pl jmqx-app -am exec:java
```

## 启动核对清单与健康探针 {#qs-verify}

启动完成后（通常不到 1 秒），依次确认以下日志与 HTTP 端点：

1. `JMQX started on ...:1883` — MQTT 监听端口已就绪。
2. `[ADMIN-PANEL] started at http://127.0.0.1:18081/admin/` — 管理控制台、API v2 与监控端点已就绪。
3. 通过无鉴权健康探针与 Prometheus 指标端点验证运行状态：

```bash
curl -i http://127.0.0.1:18081/healthz
# HTTP/1.1 200 OK -> {"status":"UP"}

curl -i http://127.0.0.1:18081/readyz
# HTTP/1.1 200 OK -> {"status":"READY"}

curl -s http://127.0.0.1:18081/metrics | grep -E '^(jmqx_|jvm_gc_pause_seconds_max)' | head -n 20
```

:::tip[管理控制台入口]
浏览器打开 `http://127.0.0.1:18081/admin/`，即可查看集群概览、在线客户端、黑名单、认证与权限、数据桥接、**SQL 规则引擎**、**日志追踪**与**节点运维**页面。管理员账号为 `admin`，密码在**首次启动时随机生成**并以 WARN 日志打印一次（启动命令加 `-Djmqx.admin.auth.password=...` 可自行指定，仅首次启动生效）。登录后浏览器只保存会话 token，不保存密码；生产环境请在控制台“修改密码”中换成自己的口令，并可通过 `jmqx.admin.panel.tls.enabled` 开启 HTTPS。
:::
