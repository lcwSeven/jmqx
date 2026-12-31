// JMQX v2 Official Website — Lightweight Progressive Enhancement (zero build step)

if (!Object.hasOwn(HTMLElement.prototype, "popover")) {
  import("https://unpkg.com/@oddbird/popover-polyfill@latest/dist/popover.min.js").catch(() => {});
}

const I18N = {
  "zh-CN": {
    "page.title": "JMQX v2 — Java 25 高性能分布式 MQTT 3.1.1 & 5.0 Broker",
    "skip": "跳转到正文",
    "nav.menu": "菜单",
    "nav.features": "核心能力",
    "nav.solutions": "场景方案",
    "nav.architecture": "架构",
    "nav.integrations": "集成生态",
    "nav.comparison": "对比",
    "nav.docs": "文档",
    "nav.deploy": "立即部署",
    "theme.toDark": "切换到深色主题",
    "theme.toLight": "切换到浅色主题",
    "hero.pill": "Java 25 LTS · Netty 4.2 io_uring · SQL Rule Engine",
    "hero.title1": "面向物联网与实时数据流的",
    "hero.title2": "统一分布式 MQTT 平台",
    "hero.lead": "以 Java 25 虚拟线程、Generational ZGC、Netty 4.2 原生传输、Multi-Raft 分片共识与统一 9 列族 RocksDB 构建高性能 MQTT 3.1.1 & 5.0 Broker，内置 EMQX 风格 SQL 规则引擎与云原生可观测体系。",
    "hero.ctaStart": "立即部署",
    "hero.ctaDocs": "阅读官方文档",
    "hero.ctaGithub": "查看 GitHub 源码",
    "hero.ctaArch": "架构设计白皮书",
    "flow.pause": "暂停动画",
    "flow.play": "播放动画",
    "stat.runtime": "分代 ZGC + Compact Headers + 虚拟线程",
    "stat.transport": "io_uring / Epoll / KQueue 原生传输",
    "stat.storage": "统一 64 MB 缓存 · MQueue / Session 持久化",
    "stat.cluster": "分片共识 · K8s dns:// 动态成员发现",
    "ribbon.label": "技术底座",
    "features.kicker": "CORE CAPABILITIES",
    "features.title": "为大规模物联网连接打造的核心能力",
    "features.subtitle": "对标 EMQX 5.x 架构设计，在 Java 25 生态内打通传输、路由、存储、集群与规则引擎全链路。",
    "p1.desc": "单 RocksDB 实例统一管理全部持久化列族",
    "p2.desc": "双层路由精确主题零集合分配直达",
    "p3.desc": "Republish / Kafka / JDBC / Webhook / Log",
    "p4.desc": "MQTT 5.0 优雅排水支持零中断滚动发布",
    "f1.title": "原生传输与零拷贝扇出",
    "f1.desc": "MQTT / MQTTS / WS / WSS 四端口共享同一组 Netty 4.2 原生 EventLoopGroup；QoS 0 广播采用预编码线帧与引用计数 ByteBuf 零拷贝复用，日志全异步非阻塞。",
    "f2.title": "双层路由与无锁共享订阅",
    "f2.desc": "精确主题走 O(1) 哈希表，通配符走懒初始化无正则 Trie；SharedSubscriptionManager 基于不可变快照数组实现读路径零锁零拷贝。",
    "f3.title": "统一 9 列族 RocksDB 存储",
    "f3.desc": "共享 64 MB LRUCache、WriteBufferManager、Bloom Filter 与 LZ4 压缩；RetainedTopicIndex 消除全表扫描，cf_mqueue 与 cf_session 重启自动恢复。",
    "f4.title": "MQTT 3.1.1 & 5.0 核心对齐",
    "f4.desc": "完整支持 Topic Alias、Receive Maximum 流控、Maximum Packet Size、Will Delay Interval、Subscription Identifier、No Local、Retain As Published 与消息过期。",
    "f5.title": "Cluster 2.0 多分片共识",
    "f5.desc": "SOFAJRaft Multi-Raft 分片（control / route / session）共享单一 RPC Server 与微批提交；全双工多路复用 RPC、TLV 条带化数据面与 K8s dns:// 租约发现开箱即用。",
    "f6.title": "虚拟线程安全舱壁与运维",
    "f6.desc": "Auth/ACL 快路径零切换 + 虚拟线程 Bulkhead 隔离 + Caffeine 有界缓存 + Lettuce 单连接 MGET；内置 Prometheus /metrics、/readyz、REST API v2 与 Vue 3 控制台。",
    "sol.kicker": "SOLUTIONS & SQL RULE ENGINE",
    "sol.title": "覆盖关键物联网场景，实时 SQL 路由与分发",
    "sol.subtitle": "通过零反射编译期 SQL AST 与 Multi-Raft 规则同步（admin.rules），一条规则即可打通海量终端与下游数据系统。",
    "sol.tab.iov": "车联网 IoV",
    "sol.tab.iiot": "工业物联网 IIoT",
    "sol.tab.energy": "智能能源与告警",
    "sol.tab.webhook": "实时事件与 Webhook",
    "sol.iov.t": "车联网海量长连接与轨迹流",
    "sol.iov.d": "利用持久化离线 MQueue（cf_mqueue）与会话订阅快照（cf_session）应对隧道弱网重连，结合 Kafka 微批 Sink 将车辆 telemetry 高吞吐导入实时数仓。",
    "sol.iov.c1": "MQTT 5.0 Topic Alias 大幅压缩蜂窝网络报文头",
    "sol.iov.c2": "Receive Maximum 与有界 MQueue 保护慢消费终端",
    "sol.iov.c3": "KafkaBatchedRuleSink 支持 LZ4 压缩与动态主题模板",
    "sol.iiot.t": "工业设备数据采集与批量入库",
    "sol.iiot.d": "产线 PLC 与网关毫秒级上报指标，规则引擎在虚拟线程中完成过滤与字段提取，通过 HikariCP + JDBC executeBatch 高效批量落库。",
    "sol.iiot.c1": "隔离微批队列 + 指数退避重试 + 死信计数",
    "sol.iiot.c2": "支持 _json 整包透传或任意字段参数绑定",
    "sol.iiot.c3": "单节点故障由 Multi-Raft 多数派自动接管",
    "sol.energy.t": "智能能源实时告警与重发布",
    "sol.energy.d": "直接在 Broker 内部用 SQL 表达式筛选异常读数，使用 RepublishRuleSink 自动派发至告警主题并防循环投递。",
    "sol.energy.c1": "内置 upper / lower / trim / coalesce / regex_match 等函数",
    "sol.energy.c2": "通过 REST API v2 热更新，无需重启节点",
    "sol.energy.c3": "规则自动经 admin.rules 复制到全部集群节点",
    "sol.wh.t": "声明式 rules.yaml 与 Webhook 回调",
    "sol.wh.d": "支持 GitOps 声明式配置管理，启动时自动加载默认规则并通过 WebhookSink 推送给业务微服务或 AI 推理服务。",
    "sol.wh.c1": "支持通过 -Djmqx.rules.file 挂载 ConfigMap",
    "sol.wh.c2": "RocksDB 持久化变更优先级高于静态 YAML 默认",
    "sol.wh.c3": "Vue 3 管理控制台提供可视化规则与统计指标",
    "arch.kicker": "ARCHITECTURE",
    "arch.title": "控制面与数据面分离的云原生架构",
    "arch.subtitle": "Core 节点运行 Multi-Raft 分片共识，Replicant 节点无状态按连接数弹性扩缩容。",
    "arch.p1.title": "Core 共识节点（StatefulSet）",
    "arch.p1.desc": "3 副本组成 Raft 多数派，按域名分片承载路由、会话、保留消息与 SQL 规则（admin.rules）写入，支持微批提交。",
    "arch.p2.title": "Replicant 接入节点（HPA）",
    "arch.p2.desc": "无状态按连接数自动扩缩容，通过全双工多路复用 RPC 拉取增量元数据，配合条带化 TLV 长连接跨节点转发。",
    "arch.p3.title": "统一存储与零停机演进",
    "arch.p3.desc": "支持 STRICT / BALANCED / MEMORY_FIRST 三种耐久性档位，滚动发布时通过 preStop 触发 DISCONNECT(0x8B) 优雅排水。",
    "int.kicker": "INTEGRATIONS ECOSYSTEM",
    "int.title": "无缝连接主流消息队列、数据库与云原生生态",
    "int.subtitle": "通过插件 SPI 与隔离微批规则 Sink，将设备数据安全高效地接入现有后端系统。",
    "int.c1.t": "消息与流式引擎",
    "int.c1.d": "内置异步批量生产者与主题模板渲染，支持 LZ4 压缩与退避重试。",
    "int.c2.t": "认证鉴权与数据库",
    "int.c2.d": "支持 Caffeine 有界缓存、Lettuce 单连接 MGET 与 HikariCP 连接池。",
    "int.c3.t": "可观测性与云原生",
    "int.c3.d": "开箱即用的 Kubernetes 部署清单、Prometheus 指标与 Grafana 监控大盘。",
    "cmp.kicker": "COMPARISON",
    "cmp.title": "技术选型一览",
    "cmp.subtitle": "在 JVM 生态内提供接近 Erlang/OTP 级别的高并发吞吐与工程可维护性。",
    "cmp.caption": "JMQX v2 与 EMQX 5.x 及传统 Java MQTT Broker 架构对比",
    "cmp.col.dim": "维度",
    "cmp.col.legacy": "传统 Java Broker",
    "cmp.r1.k": "运行时 / GC",
    "cmp.r1.a": "JDK 25 虚拟线程 + 分代 ZGC + Compact Headers",
    "cmp.r1.b": "BEAM 轻量进程 + 独立堆 GC",
    "cmp.r1.c": "固定 OS 线程池 + G1/Parallel GC",
    "cmp.r2.k": "网络传输",
    "cmp.r2.a": "Netty 4.2 自动 io_uring / Epoll / KQueue + 零拷贝",
    "cmp.r2.b": "Erlang socket / Epoll 原生异步 IO",
    "cmp.r2.c": "传统 NIO 或多端口独立 EventLoop",
    "cmp.r3.k": "本地持久化",
    "cmp.r3.a": "单 RocksDB 9 列族共享缓存（含 MQueue/Session/规则）",
    "cmp.r3.b": "Mria + RocksDB / 内置存储",
    "cmp.r3.c": "多 RocksDB 实例碎片或仅内存",
    "cmp.r4.k": "集群共识",
    "cmp.r4.a": "Multi-Raft 分片 + 多路复用 RPC + K8s dns://",
    "cmp.r4.b": "Mria Core/Replicant + Ekka",
    "cmp.r4.c": "单组 Raft / Gossip 或外部 MQ 桥接",
    "cmp.r5.k": "规则引擎",
    "cmp.r5.a": "编译期 SQL AST + 隔离微批 Sink（Kafka/JDBC/HTTP）",
    "cmp.r5.b": "SQL Rule Engine + 丰富连接器",
    "cmp.r5.c": "需外接 Flink / 自研消费者",
    "cmp.r6.k": "可观测与排水",
    "cmp.r6.a": "Prometheus /metrics、/readyz、0x8B 优雅排水",
    "cmp.r6.b": "Prometheus + Dashboard + 优雅停机",
    "cmp.r6.c": "基础 JMX，缺少平滑迁移",
    "qs.kicker": "QUICK START",
    "qs.title": "一分钟启动你的 JMQX v2 集群",
    "qs.subtitle": "支持 Docker 单机体验、JDK 25 Fat JAR 生产启动与 Kubernetes Core/Replicant 部署。",
    "qs.tab.ops": "探针与排水",
    "cta.title": "准备好用 Java 25 构建下一代 MQTT 基础设施了吗？",
    "cta.desc": "完整开源、单 JAR 启动、Kubernetes 原生支持，立即体验 JMQX v2.2 的高性能与简洁运维。",
    "cta.start": "立即部署",
    "cta.star": "Star on GitHub",
    "doc.quickstart": "快速开始",
    "doc.features": "功能特性",
    "doc.deployment": "部署与运维",
    "doc.bestPractices": "最佳实践",
    "doc.config": "核心配置参考",
    "doc1.t": "v2 架构重设计方案",
    "doc2.t": "部署与运维手册",
    "doc3.t": "配置项完整参考",
    "doc4.t": "集群故障演练手册",
    "doc5.t": "Kubernetes 部署包",
    "doc6.t": "Prometheus & Grafana",
    "footer.desc": "基于 Java 25 LTS、Netty 4.2、SOFAJRaft Multi-Raft 与 RocksDB 的高性能分布式 MQTT 3.1.1 & 5.0 Broker。",
    "footer.c1": "核心能力",
    "footer.c2": "开发者文档",
    "footer.c3": "部署与社区",
    "footer.sub": "基于 Java 25 LTS & Netty 4.2 构建",
    "btn.copy": "复制",
    "btn.copied": "已复制",
    "label.langNext": "EN",
    "cmp.label3": "EMQX 5.x",
    "cmp.label4": "传统 Java Broker"
  },
  "en-US": {
    "page.title": "JMQX v2 — High-Performance Distributed MQTT 3.1.1 & 5.0 Broker on Java 25",
    "skip": "Skip to main content",
    "nav.menu": "Menu",
    "nav.features": "Capabilities",
    "nav.solutions": "Solutions",
    "nav.architecture": "Architecture",
    "nav.integrations": "Integrations",
    "nav.comparison": "Compare",
    "nav.docs": "Docs",
    "nav.deploy": "Deploy Now",
    "theme.toDark": "Switch to dark theme",
    "theme.toLight": "Switch to light theme",
    "hero.pill": "Java 25 LTS · Netty 4.2 io_uring · SQL Rule Engine",
    "hero.title1": "The Unified Distributed",
    "hero.title2": "MQTT Platform for IoT",
    "hero.lead": "Built on Java 25 Virtual Threads, Generational ZGC, Netty 4.2 native transports, Multi-Raft sharded consensus, and a unified 9-CF RocksDB engine—with an EMQX-style SQL rule engine and cloud-native observability.",
    "hero.ctaStart": "Deploy Now",
    "hero.ctaDocs": "Read Docs",
    "hero.ctaGithub": "View on GitHub",
    "hero.ctaArch": "Architecture Blueprint",
    "flow.pause": "Pause",
    "flow.play": "Play",
    "stat.runtime": "Gen ZGC + Compact Headers + Virtual Threads",
    "stat.transport": "io_uring / Epoll / KQueue native transport",
    "stat.storage": "Unified 64 MB cache · persistent MQueue & Session",
    "stat.cluster": "Sharded Raft · K8s dns:// dynamic discovery",
    "ribbon.label": "POWERED BY",
    "features.kicker": "CORE CAPABILITIES",
    "features.title": "Built for massive IoT connectivity and low latency",
    "features.subtitle": "Inspired by EMQX 5.x architecture, uniting transport, routing, storage, clustering, and SQL rules on Java 25.",
    "p1.desc": "Single RocksDB instance managing all 9 column families",
    "p2.desc": "Two-tier exact topic lookup with zero Set allocation",
    "p3.desc": "Republish / Kafka / JDBC / Webhook / Log",
    "p4.desc": "MQTT 5.0 paced drain for zero-downtime rollouts",
    "f1.title": "Native Transport & Zero-Copy Fan-Out",
    "f1.desc": "MQTT, MQTTS, WS, and WSS share one Netty 4.2 native EventLoopGroup. QoS 0 broadcasts reuse pre-encoded wire frames and ref-counted ByteBuf slices with async non-blocking logging.",
    "f2.title": "Two-Tier Routing & Lock-Free $share",
    "f2.desc": "O(1) exact topic hash table paired with a lazy zero-regex wildcard Trie and immutable snapshot shared subscription dispatch.",
    "f3.title": "Unified 9-CF RocksDB Engine",
    "f3.desc": "Shared 64 MB LRUCache, WriteBufferManager, Bloom Filter, and LZ4 compression. RetainedTopicIndex eliminates full scans while cf_mqueue and cf_session survive restarts.",
    "f4.title": "MQTT 3.1.1 & 5.0 Core Alignment",
    "f4.desc": "Topic Alias, Receive Maximum flow control, Maximum Packet Size, Will Delay Interval, Subscription Identifier, No Local, Retain As Published, and message expiry.",
    "f5.title": "Cluster 2.0 Sharded Consensus",
    "f5.desc": "SOFAJRaft Multi-Raft shards (control / route / session) share one RPC server with micro-batch commits, multiplexed RPC, striped TLV transport, and K8s dns:// discovery.",
    "f6.title": "Virtual-Thread Bulkhead & Ops",
    "f6.desc": "Fast-path Auth/ACL with virtual-thread bulkheads, Caffeine caches, and single-connection Lettuce MGET. Built-in Prometheus /metrics, /readyz, REST API v2, and Vue 3 console.",
    "sol.kicker": "SOLUTIONS & SQL RULE ENGINE",
    "sol.title": "Power real-world IoT workloads with live SQL rules",
    "sol.subtitle": "Reflection-free compiled SQL AST replicated across the cluster via Multi-Raft (admin.rules) and persisted in cf_admin.",
    "sol.tab.iov": "Connected Vehicles",
    "sol.tab.iiot": "Industrial IoT",
    "sol.tab.energy": "Smart Energy & Alerts",
    "sol.tab.webhook": "Webhooks & GitOps",
    "sol.iov.t": "Massive vehicle connections & telemetry streams",
    "sol.iov.d": "Persistent offline MQueue (cf_mqueue) and session snapshots (cf_session) absorb tunnel disconnects while KafkaBatchedRuleSink streams GPS telemetry downstream.",
    "sol.iov.c1": "MQTT 5.0 Topic Alias shrinks cellular packet headers",
    "sol.iov.c2": "Receive Maximum & bounded MQueue protect slow devices",
    "sol.iov.c3": "KafkaBatchedRuleSink with LZ4 compression & topic templates",
    "sol.iiot.t": "High-frequency factory telemetry & batch inserts",
    "sol.iiot.d": "Filter and project PLC metrics in virtual threads, writing directly to MySQL/PostgreSQL using HikariCP + JDBC executeBatch.",
    "sol.iiot.c1": "Isolated bounded queues, backoff retries, and dead-letter counters",
    "sol.iiot.c2": "Supports _json payloads or explicit field parameter binding",
    "sol.iiot.c3": "Multi-Raft quorum automatically handles node failures",
    "sol.energy.t": "Realtime anomaly detection & republishing",
    "sol.energy.d": "Filter abnormal readings inside the broker using SQL functions and dispatch alerts via RepublishRuleSink with loop protection.",
    "sol.energy.c1": "Built-in upper, lower, trim, coalesce, regex_match functions",
    "sol.energy.c2": "Hot-reload rules via REST API v2 with zero restart",
    "sol.energy.c3": "Automatically replicated to all nodes via admin.rules",
    "sol.wh.t": "Declarative rules.yaml & Webhook callbacks",
    "sol.wh.d": "Manage default rules in GitOps style and forward structured JSON events to microservices or AI inference endpoints.",
    "sol.wh.c1": "Mount external ConfigMaps via -Djmqx.rules.file",
    "sol.wh.c2": "RocksDB-persisted edits take precedence over YAML defaults",
    "sol.wh.c3": "Vue 3 Admin Console shows live match & sink metrics",
    "arch.kicker": "ARCHITECTURE",
    "arch.title": "Decoupled control and data planes",
    "arch.subtitle": "Stateful Core nodes run Multi-Raft consensus while stateless Replicants autoscale on connection load.",
    "arch.p1.title": "Core Consensus Nodes (StatefulSet)",
    "arch.p1.desc": "3 replicas form Raft quorums across control, route, and session domains with micro-batch commits and replicated admin.rules.",
    "arch.p2.title": "Replicant Edge Nodes (HPA)",
    "arch.p2.desc": "Autoscale purely on connection load using multiplexed RPC metadata streaming and striped TLV forwarding.",
    "arch.p3.title": "Unified Storage & Zero-Downtime Rollouts",
    "arch.p3.desc": "Choose STRICT, BALANCED, or MEMORY_FIRST durability. Kubernetes preStop hooks trigger paced DISCONNECT(0x8B) draining.",
    "int.kicker": "INTEGRATIONS ECOSYSTEM",
    "int.title": "Connect streaming, databases, and cloud-native tools",
    "int.subtitle": "Plugin SPIs and isolated batched rule sinks bridge device telemetry cleanly into your backend stack.",
    "int.c1.t": "Messaging & Streaming",
    "int.c1.d": "Async batched producers with topic templating, LZ4 compression, and retries.",
    "int.c2.t": "Auth & Databases",
    "int.c2.d": "Caffeine bounded caches, single-connection Lettuce MGET, and HikariCP pools.",
    "int.c3.t": "Observability & Cloud",
    "int.c3.d": "Production Kubernetes manifests, Prometheus ServiceMonitor, and Grafana dashboard.",
    "cmp.kicker": "COMPARISON",
    "cmp.title": "Architecture comparison",
    "cmp.subtitle": "Bringing Erlang/OTP-class concurrency and operational maturity to the modern JVM ecosystem.",
    "cmp.caption": "Architecture comparison: JMQX v2 vs EMQX 5.x vs Legacy Java Brokers",
    "cmp.col.dim": "Dimension",
    "cmp.col.legacy": "Legacy Java Broker",
    "cmp.r1.k": "Runtime / GC",
    "cmp.r1.a": "JDK 25 Virtual Threads + Gen ZGC + Compact Headers",
    "cmp.r1.b": "BEAM lightweight processes + per-process GC",
    "cmp.r1.c": "Fixed OS thread pools + G1/Parallel GC",
    "cmp.r2.k": "Transport",
    "cmp.r2.a": "Netty 4.2 auto io_uring / Epoll / KQueue + zero-copy",
    "cmp.r2.b": "Erlang socket / Epoll native async IO",
    "cmp.r2.c": "Legacy NIO or separate per-port EventLoops",
    "cmp.r3.k": "Local Storage",
    "cmp.r3.a": "Unified 9-CF RocksDB (MQueue/Session/Rules)",
    "cmp.r3.b": "Mria + RocksDB / built-in store",
    "cmp.r3.c": "Fragmented RocksDB instances or memory-only",
    "cmp.r4.k": "Consensus",
    "cmp.r4.a": "Multi-Raft shards + multiplexed RPC + K8s dns://",
    "cmp.r4.b": "Mria Core/Replicant + Ekka",
    "cmp.r4.c": "Single Raft/Gossip or external MQ bridge",
    "cmp.r5.k": "Rule Engine",
    "cmp.r5.a": "Compiled SQL AST + isolated batched sinks",
    "cmp.r5.b": "SQL Rule Engine + broad connectors",
    "cmp.r5.c": "Requires external Flink / custom consumer",
    "cmp.r6.k": "Observability & Drain",
    "cmp.r6.a": "Prometheus /metrics, /readyz, 0x8B graceful drain",
    "cmp.r6.b": "Prometheus + Dashboard + graceful stop",
    "cmp.r6.c": "Basic JMX without paced drain",
    "qs.kicker": "QUICK START",
    "qs.title": "Launch JMQX v2 in one minute",
    "qs.subtitle": "Run locally with Docker, package a JDK 25 Fat JAR, or deploy Core/Replicant clusters on Kubernetes.",
    "qs.tab.ops": "Probes & Drain",
    "cta.title": "Ready to build next-gen MQTT infrastructure on Java 25?",
    "cta.desc": "Open source, single-JAR startup, Kubernetes-native — try JMQX v2.2 today.",
    "cta.start": "Deploy Now",
    "cta.star": "Star on GitHub",
    "doc.quickstart": "Quick Start",
    "doc.features": "Features",
    "doc.deployment": "Deployment & Ops",
    "doc.bestPractices": "Best Practices",
    "doc.config": "Configuration Ref",
    "doc1.t": "v2 Architecture Blueprint",
    "doc2.t": "Deployment & Operations",
    "doc3.t": "Configuration Reference",
    "doc4.t": "Cluster Failure Drill",
    "doc5.t": "Kubernetes Pack",
    "doc6.t": "Prometheus & Grafana",
    "footer.desc": "High-performance distributed MQTT 3.1.1 & 5.0 broker built on Java 25 LTS, Netty 4.2, SOFAJRaft Multi-Raft, and RocksDB.",
    "footer.c1": "Capabilities",
    "footer.c2": "Documentation",
    "footer.c3": "Deploy & Community",
    "footer.sub": "Built with Java 25 LTS & Netty 4.2",
    "btn.copy": "Copy",
    "btn.copied": "Copied",
    "label.langNext": "中文",
    "cmp.label3": "EMQX 5.x",
    "cmp.label4": "Legacy Java Broker"
  }
};

const announcer = document.getElementById("live-announcer");
function announce(text) {
  if (!announcer) return;
  announcer.textContent = "";
  requestAnimationFrame(() => {
    announcer.textContent = text;
  });
}

// 1. Bilingual i18n
let currentLang = "zh-CN";
try {
  const saved = localStorage.getItem("jmqx-site-lang");
  if (saved === "zh-CN" || saved === "en-US") currentLang = saved;
} catch {}

const showcase = document.getElementById("hero-showcase");
const motionToggleBtn = document.getElementById("flow-motion-toggle");

function updateMotionButtonLabel() {
  if (!motionToggleBtn || !showcase) return;
  const dict = I18N[currentLang] || I18N["zh-CN"];
  const paused = showcase.classList.contains("is-paused");
  motionToggleBtn.textContent = paused ? dict["flow.play"] : dict["flow.pause"];
}

function applyLang(lang) {
  currentLang = lang;
  const dict = I18N[lang] || I18N["zh-CN"];
  document.documentElement.lang = lang;
  document.title = dict["page.title"];
  document.querySelectorAll("[data-i18n]").forEach((el) => {
    const key = el.getAttribute("data-i18n");
    if (dict[key]) el.textContent = dict[key];
  });
  const langLabel = document.getElementById("lang-label");
  if (langLabel) langLabel.textContent = dict["label.langNext"];

  const table = document.getElementById("comparison-table");
  if (table) {
    table.style.setProperty("--label-2", '"JMQX v2"');
    table.style.setProperty("--label-3", JSON.stringify(dict["cmp.label3"]));
    table.style.setProperty("--label-4", JSON.stringify(dict["cmp.label4"]));
  }
  updateMotionButtonLabel();
}

applyLang(currentLang);
document.getElementById("lang-toggle")?.addEventListener("click", () => {
  const next = currentLang === "zh-CN" ? "en-US" : "zh-CN";
  applyLang(next);
  try { localStorage.setItem("jmqx-site-lang", next); } catch {}
});

// Accessible Pause/Play control for continuous SVG data-flow animation (WCAG 2.2.2)
motionToggleBtn?.addEventListener("click", () => {
  if (!showcase) return;
  showcase.classList.toggle("is-paused");
  updateMotionButtonLabel();
});

// 2. Two-state dark/light/system theme toggle
const colorSchemeMeta = document.querySelector('meta[name="color-scheme"]');
const osDarkQuery = window.matchMedia("(prefers-color-scheme: dark)");

function getRenderedScheme() {
  const metaVal = colorSchemeMeta?.content;
  if (metaVal === "dark" || metaVal === "light") return metaVal;
  return osDarkQuery.matches ? "dark" : "light";
}

function setColorSchemeMeta(stored) {
  if (!colorSchemeMeta) return;
  colorSchemeMeta.content = stored === "dark" || stored === "light" ? stored : "light dark";
}

document.getElementById("theme-toggle")?.addEventListener("click", () => {
  const current = getRenderedScheme();
  const target = current === "dark" ? "light" : "dark";
  const osScheme = osDarkQuery.matches ? "dark" : "light";
  try {
    if (target === osScheme) {
      localStorage.removeItem("color-scheme");
      setColorSchemeMeta(null);
    } else {
      localStorage.setItem("color-scheme", target);
      setColorSchemeMeta(target);
    }
  } catch {
    setColorSchemeMeta(target === osScheme ? null : target);
  }
});

window.addEventListener("storage", (event) => {
  if (event.key === "color-scheme") {
    setColorSchemeMeta(event.newValue);
  }
});

// 3. Responsive Navbar (native popover when narrow, inline when row fits)
const header = document.getElementById("site-header");
const headerInner = header?.querySelector(".header-inner");
const siteMenu = document.getElementById("site-menu");
let lastHeaderWidth = 0;

function syncNavbarLayout() {
  if (!header || !headerInner || !siteMenu) return;
  const wasOpen = !header.classList.contains("is-wide") && siteMenu.matches(":popover-open");

  header.classList.add("is-measuring");
  header.classList.add("is-wide");
  siteMenu.removeAttribute("popover");
  const fits = headerInner.scrollWidth <= headerInner.clientWidth;

  if (!fits) {
    header.classList.remove("is-wide");
    siteMenu.setAttribute("popover", "auto");
    if (wasOpen && typeof siteMenu.showPopover === "function") {
      try { siteMenu.showPopover(); } catch {}
    }
  }

  requestAnimationFrame(() => header.classList.remove("is-measuring"));
}

if (header && siteMenu && "ResizeObserver" in window) {
  const ro = new ResizeObserver((entries) => {
    const headerEntry = entries.find((e) => e.target === header);
    const width = headerEntry ? headerEntry.contentRect.width : header.getBoundingClientRect().width;
    const isWide = header.classList.contains("is-wide");
    if (isWide || width > lastHeaderWidth || !headerEntry) {
      syncNavbarLayout();
    }
    lastHeaderWidth = width;
  });
  ro.observe(header);
  ro.observe(siteMenu);
}
syncNavbarLayout();

siteMenu?.addEventListener("click", (event) => {
  const link = event.target.closest("a");
  if (!link || header?.classList.contains("is-wide")) return;
  if (siteMenu.matches(":popover-open") && typeof siteMenu.hidePopover === "function") {
    try { siteMenu.hidePopover(); } catch {}
  }
});

const navLinks = Array.from(document.querySelectorAll('.site-menu a[href^="#"]'));
const trackedSections = navLinks
  .map((link) => document.querySelector(link.getAttribute("href")))
  .filter(Boolean);

if (trackedSections.length && "IntersectionObserver" in window) {
  const sectionObserver = new IntersectionObserver((entries) => {
    const visible = entries
      .filter((e) => e.isIntersecting)
      .sort((a, b) => b.intersectionRatio - a.intersectionRatio)[0];
    if (!visible) return;
    const id = `#${visible.target.id}`;
    navLinks.forEach((link) => {
      if (link.getAttribute("href") === id) link.setAttribute("aria-current", "location");
      else link.removeAttribute("aria-current");
    });
  }, { rootMargin: "-20% 0px -60% 0px", threshold: [0.1, 0.4, 0.7] });
  trackedSections.forEach((sec) => sectionObserver.observe(sec));
}

// 4. Accessible Tabs (with hidden="until-found", beforematch, and focusgroup keyboard fallback)
const hasNativeFocusGroup = Object.hasOwn(HTMLElement.prototype, "focusGroup");

document.querySelectorAll(".tabs").forEach((tabsRoot) => {
  const tabs = Array.from(tabsRoot.querySelectorAll('.tablist button[id]'));
  const panels = Array.from(tabsRoot.querySelectorAll('[role="tabpanel"]'));

  function selectTab(selected, moveFocus = false) {
    tabs.forEach((tab) => {
      const active = tab === selected;
      tab.setAttribute("aria-selected", String(active));
      tab.toggleAttribute("focusgroupstart", active);
      if (!hasNativeFocusGroup) {
        tab.tabIndex = active ? 0 : -1;
      }
      if (active) {
        tab.scrollIntoView({ block: "nearest", inline: "nearest", container: "nearest" });
      }
    });
    panels.forEach((panel) => {
      const match = panel.getAttribute("aria-labelledby") === selected.id;
      if (match) {
        panel.hidden = false;
        panel.tabIndex = 0;
      } else {
        panel.hidden = "until-found";
        panel.removeAttribute("tabindex");
      }
    });
    if (moveFocus) selected.focus();
  }

  tabs.forEach((tab, index) => {
    if (!hasNativeFocusGroup) {
      tab.tabIndex = tab.getAttribute("aria-selected") === "true" ? 0 : -1;
    }
    tab.addEventListener("click", () => selectTab(tab));
    tab.addEventListener("focus", () => selectTab(tab));
    tab.addEventListener("keydown", (event) => {
      if (hasNativeFocusGroup) return;
      let nextIdx = index;
      if (event.key === "ArrowRight") nextIdx = (index + 1) % tabs.length;
      else if (event.key === "ArrowLeft") nextIdx = (index - 1 + tabs.length) % tabs.length;
      else if (event.key === "Home") nextIdx = 0;
      else if (event.key === "End") nextIdx = tabs.length - 1;
      else return;
      event.preventDefault();
      selectTab(tabs[nextIdx], true);
    });
  });

  panels.forEach((panel) => {
    panel.addEventListener("beforematch", () => {
      const tab = tabs.find((t) => t.id === panel.getAttribute("aria-labelledby"));
      if (tab) selectTab(tab);
    });
  });
});

// 5. Copy-to-clipboard buttons
document.querySelectorAll("[data-copy]").forEach((btn) => {
  btn.addEventListener("click", async () => {
    const code = btn.closest(".code-block")?.querySelector("code");
    if (!code) return;
    const dict = I18N[currentLang] || I18N["zh-CN"];
    try {
      await navigator.clipboard.writeText(code.textContent);
      btn.textContent = dict["btn.copied"];
      announce(dict["btn.copied"]);
      setTimeout(() => {
        btn.textContent = (I18N[currentLang] || I18N["zh-CN"])["btn.copy"];
      }, 1500);
    } catch {
      announce("Copy failed");
    }
  });
});
