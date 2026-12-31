# JMQX v2

[English](README.md) | **简体中文**

> 基于 **Java 25 LTS + Netty 4.2 原生传输（`io_uring` / Epoll / KQueue）** 的高性能分布式 MQTT 3.1.1 & 5.0 Broker，对标并可替代 EMQX 5.x。

[![Website](https://img.shields.io/badge/Docs-lcwseven.github.io%2Fjmqx-00b173)](https://lcwseven.github.io/jmqx/?lang=zh-CN)
[![Java](https://img.shields.io/badge/Java-25%20LTS-0284c7)](https://openjdk.org/)
[![Netty](https://img.shields.io/badge/Netty-4.2.5-6d28d9)](https://netty.io/)
[![License](https://img.shields.io/badge/License-See%20LICENSE-475569)](LICENSE)

## 官方网站与完整文档

全部使用指南、部署手册、调优最佳实践与参数表已集中维护在官方文档站（支持深浅主题、全文搜索、代码一键复制与中英文切换）：

- **官方网站**：https://lcwseven.github.io/jmqx/?lang=zh-CN
- **快速开始**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#quickstart
- **功能特性**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#features
- **部署与运维**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#deployment
- **最佳实践**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#best-practices
- **配置参考**：https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#config
- **架构设计白皮书**：[docs/10-v2-architecture-design.md](docs/10-v2-architecture-design.md)

## 核心特性

- **原生传输与零拷贝扇出**：四端口（MQTT / MQTTS / WS / WSS）共享 Netty 4.2 原生 `MultiThreadIoEventLoopGroup`，QoS 0 预编码广播帧与双层无锁路由（O(1) 精确表 + 无正则 Trie）。
- **统一 9 列族 RocksDB 存储**：共享 64 MB 缓存与 LZ4 压缩，`cf_mqueue` 离线队列、`cf_session` 订阅快照与 `cf_admin` SQL 规则均支持重启自动恢复。
- **MQTT 3.1.1 & 5.0 核心对齐**：支持 `Topic Alias`、`Receive Maximum` 流控、`Will Delay`、`Subscription Identifier`、`No Local`、`Retain As Published` 与消息过期。
- **Cluster 2.0 多分片共识**：`ConsensusEngine` SPI + SOFAJRaft Multi-Raft、全双工多路复用 RPC、条带化 TLV 数据面与 K8s `dns://` 租约发现。
- **SQL 规则引擎与云原生运维**：EMQX 风格编译期 AST、`republish / webhook / kafka / jdbc / log` 隔离微批 Sink、Prometheus `/metrics`、REST API v2 与 `DISCONNECT(0x8B)` 优雅排水。

## 30 秒快速开始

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

启动后访问控制台 `http://127.0.0.1:18081/admin/`（默认账号 `admin / public`），探针与指标见 `/healthz`、`/readyz`、`/metrics`。更多部署与调优细节请前往 **[官方文档站](https://lcwseven.github.io/jmqx/docs.html?lang=zh-CN#deployment)**。

## 仓库目录

- `jmqx-*`：10 个 Maven 模块（`common` / `protocol` / `rule` / `plugin` / `cluster` / `core` / `transport` / `bench` / `app`）
- `deploy/`：Kubernetes StatefulSet / Deployment / HPA、Prometheus `ServiceMonitor` 与 Grafana 大盘
- `website/`：官方网站与文档站源码（由 [.github/workflows/pages.yml](.github/workflows/pages.yml) 自动发布至 GitHub Pages）
- `docs/`：设计文档与分册 Markdown（见 [docs/README.md](docs/README.md)）

## 许可证

见 [LICENSE](LICENSE)。
