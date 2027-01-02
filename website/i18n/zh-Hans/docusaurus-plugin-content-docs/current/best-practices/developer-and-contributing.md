---
sidebar_position: 4
title: "开发者与贡献指南"
description: "10 模块 Maven 架构全景、本地构建与 CI 验证命令（Spotless、Checkstyle、JaCoCo 60% 行覆盖率底线、Testcontainers、第三方互操作测试）、Docusaurus 文档预览及核心规范索引。"
---

JMQX 是基于 Java 25 LTS、Netty 4.2、SOFAJRaft 与 RocksDB 构建的多模块 Maven 项目。本文梳理仓库全部 10 个核心模块职责、与 CI 完全一致的本地验证命令，以及架构和代码规范入口。

## 环境前提

- **JDK 25 LTS**（编译目标为 `--release 25`）。
- **Docker** 与 **Docker Compose**（可选，用于运行 `ExternalProvidersTestcontainersTest` 与本地集群测试）。
- **Node.js 22+**（可选，用于运行 `mqttjs-interop.mjs` 与本地预览 Docusaurus 文档站点）。
- 无需全局安装 Maven，直接使用仓库自带的 `./mvnw` 包装脚本。

## 10 模块 Maven 架构全景

根 [`pom.xml`](https://github.com/lcwSeven/jmqx/blob/master/pom.xml)（`com.jmqx:jmqx:1.2.0`）将项目划分为 10 个职责清晰的模块，并附带一个独立的 SPI 插件示例工程：

```mermaid
flowchart TB
    SPI["jmqx-spi"] --> PROTO["jmqx-protocol"]
    COMMON["jmqx-common"] --> PROTO
    PROTO --> CORE["jmqx-core"]
    COMMON --> RULE["jmqx-rule"]
    SPI --> RULE
    PROTO --> PLUGIN["jmqx-plugin"]
    COMMON --> CLUSTER["jmqx-cluster"]
    CLUSTER --> CORE
    CORE --> TRANSPORT["jmqx-transport"]
    TRANSPORT --> APP["jmqx-app"]
    RULE --> APP
    PLUGIN --> APP
    COMMON --> BENCH["jmqx-bench"]
```

| 模块 | 职责说明 |
| :--- | :--- |
| `jmqx-spi` | 零外部依赖的 `ServiceLoader` 扩展契约，涵盖生命周期钩子、消息桥接与自定义规则 Sink（参见 [SPI 插件开发](../features/spi-plugins.md)） |
| `jmqx-common` | 公共工具类、统一日志门面（`Loggers`）与基础配置原语 |
| `jmqx-protocol` | Broker 消息处理器与认证/授权 SPI 协议契约 |
| `jmqx-rule` | SQL 规则解析器、表达式求值器与批量写入 Sink（Webhook、Kafka、JDBC、Republish） |
| `jmqx-plugin` | 认证、ACL 与消息桥接实现（Redis、MySQL、PostgreSQL、HTTP、Kafka、RocketMQ） |
| `jmqx-cluster` | Multi-Raft 元数据共识（SOFAJRaft）、租约成员发现、复制同步与零拷贝跨节点传输 |
| `jmqx-core` | MQTT 3.1.1 / 5.0 协议引擎、会话管理、主题匹配、QoS 0/1/2、统一 RocksDB 持久化与链路追踪 |
| `jmqx-transport` | 基于 Netty 4.2 原生传输（`io_uring`、`epoll`、`kqueue`、`nio`）的 TCP、MQTTS、WebSocket、WSS 监听器 |
| `jmqx-bench` | 基于 Netty 的 MQTT 压测客户端（`JmqxBenchApplication`）与 JMH `BrokerHotPathBenchmark` 微基准套件 |
| `jmqx-app` | 可执行 Fat JAR（`jmqx-app.jar`）、REST API v2、Prometheus `/metrics` 与内置管理控制台 |
| `examples/spi-plugin-demo` | 独立示例工程，演示 `BrokerLifecycleHook` 与 `RuleSinkPlugin` 的打包与加载 |

### 关键工具链与依赖版本

| 组件 | 版本（取自 `pom.xml`） |
| :--- | :--- |
| Java release | `25` |
| Netty | `4.2.22.Final` |
| Caffeine / Lettuce / Jackson | `3.2.0` / `6.5.5.RELEASE` / `2.23.1` |
| Micrometer / OkHttp / SnakeYAML | `1.18.1` / `4.12.0` / `2.2` |
| SLF4J / Logback | `2.0.20` / `1.4.14` |
| JUnit Jupiter / JMH | `5.10.2` / `1.37` |
| `maven-compiler-plugin` / `maven-surefire-plugin` | `3.16.0` / `3.7.0` |
| `spotless-maven-plugin` | `3.12.0` |
| `maven-checkstyle-plugin` / Checkstyle | `3.6.0` / `10.21.4` |
| `jacoco-maven-plugin` | `0.8.14` |

## 本地构建与 CI 验证命令

每个 Pull Request 都会执行 `.github/workflows/ci.yml`。建议在提交 PR 前本地完整跑通以下检查：

### 1. 代码格式化、Checkstyle、单元测试与 JaCoCo 覆盖率

```bash
# 自动格式化 Java 文件、补全 Apache 2.0 许可头并整理 import 顺序
./mvnw -B spotless:apply

# 仅校验格式（Maven validate 阶段自动强制执行）
./mvnw -B spotless:check

# 对主代码与测试代码执行 Checkstyle 静态检查（config/checkstyle/checkstyle.xml）
./mvnw -B checkstyle:check

# 完整 CI 门禁：Spotless + Checkstyle + 编译 + 测试 + JaCoCo XML/HTML 报告
./mvnw -B clean test
```

JaCoCo 覆盖率报告输出至 `<module>/target/site/jacoco/`。CI 强制校验**全仓库总行覆盖率不低于 60.0%**，低于阈值将导致构建失败。

### 2. 打包与独立 SPI 示例验证

```bash
# 打包可执行 Fat JAR（jmqx-app/target/jmqx-app.jar）
./mvnw -B -pl jmqx-app -am -DskipTests package

# 将 jmqx-spi 安装至本地仓库并验证示例插件工程
./mvnw -B -pl jmqx-spi -am -DskipTests install
./mvnw -B -f examples/spi-plugin-demo/pom.xml test
```

### 3. Testcontainers 外部依赖集成测试

`ExternalProvidersTestcontainersTest` 会通过 Testcontainers `1.21.4` 自动拉起真实的 `redis:7-alpine`、`postgres:16-alpine` 与 `apache/kafka-native:3.8.0` 容器，验证 `RedisAuthProvider`、`RedisAclAuthorizer`、`JdbcAuthProvider`、`JdbcBatchedRuleSink`、`KafkaBatchedRuleSink` 与 `KafkaMessageBridge`。

```bash
# 需启动本地 Docker 守护进程（未启动时自动跳过）
./mvnw -B -pl jmqx-plugin -Dtest=ExternalProvidersTestcontainersTest test
```

### 4. 第三方 MQTT 客户端互操作测试

```bash
# Eclipse Paho MQTT v3 & v5（TCP、WebSocket、MQTT 5.0 属性、$share、遗嘱、0x8E 接管）
./mvnw -B -pl jmqx-app -Dtest=PahoMqttInteropTest test

# MQTT.js 5.x 互操作（Node.js 22）
node scripts/interop/mqttjs-interop.mjs

# Mosquitto CLI 互操作（mosquitto_pub / mosquitto_sub）
./scripts/interop/mosquitto-interop.sh
```

`jmqx-bench` 与 JMH 微基准命令请参见 [基准测试与性能调优](./benchmarks-and-tuning.md)。

### 5. Docusaurus 3 文档站点本地预览

修改文档后，可在提交前同时校验中英文构建与死链检查：

```bash
cd website
npm install
npm start          # 启动热重载开发服务器（默认英文 locale）
npm run build      # 严格生产构建，校验全部 locale 与失效链接
```

:::note Git blame 洁净配置
克隆仓库后建议执行一次 `git config blame.ignoreRevsFile .git-blame-ignore-revs`，避免批量格式化提交干扰代码溯源。
:::

## 核心工程规范与治理文档

- **架构设计文档**：[`docs/10-architecture-design.md`](https://github.com/lcwSeven/jmqx/blob/master/docs/10-architecture-design.md) — 分层约束、Multi-Raft 状态机与热路径设计。
- **Java 代码风格规范**：[`docs/CODE_STYLE.md`](https://github.com/lcwSeven/jmqx/blob/master/docs/CODE_STYLE.md) — 格式规范、import 顺序、`<= 600` 行类内聚目标、Netty `EventLoop` 非阻塞铁律与 `ByteBuf` 生命周期管理。
- **贡献流程**：[`CONTRIBUTING.md`](https://github.com/lcwSeven/jmqx/blob/master/CONTRIBUTING.md) — Conventional Commits 提交规范（`feat(core): ...`、`fix(cluster): ...`、`docs: ...`）、PR 清单与评审流程。
- **安全策略**：[`SECURITY.md`](https://github.com/lcwSeven/jmqx/blob/master/SECURITY.md) — 支持版本（`1.2.x`）、通过 GitHub Security Advisories 私密披露漏洞的流程及响应 SLA。

:::tip PR 黄金准则
严禁在 Netty `EventLoop` 线程上执行磁盘 I/O、RocksDB 写入、JDBC/Redis/HTTP 调用或 Raft 共识等待；所有 `ByteBuf` 引用必须在 `try`/`finally` 或 `ReferenceCountUtil.safeRelease(...)` 中显式释放。
:::
