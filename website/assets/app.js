// JMQX v2 Official Website — Lightweight Progressive Enhancement (zero build step)

// Feature-detect native Popover API and load polyfill only when missing.
if (!Object.hasOwn(HTMLElement.prototype, "popover")) {
  import("https://unpkg.com/@oddbird/popover-polyfill@latest/dist/popover.min.js").catch(() => {});
}

const I18N = {
  "zh-CN": {
    "page.title": "JMQX v2 — Java 25 高性能分布式 MQTT 3.1.1 & 5.0 Broker",
    "skip": "跳转到正文",
    "nav.menu": "菜单",
    "nav.features": "核心特性",
    "nav.architecture": "架构设计",
    "nav.rules": "SQL 规则引擎",
    "nav.comparison": "对比",
    "nav.quickstart": "快速开始",
    "nav.docs": "文档",
    "theme.toDark": "切换到深色主题",
    "theme.toLight": "切换到浅色主题",
    "hero.eyebrow": "Java 25 LTS · Netty 4.2 io_uring · MQTT 3.1.1 & 5.0",
    "hero.title1": "面向云原生时代的",
    "hero.title2": "高性能分布式 MQTT Broker",
    "hero.lead": "JMQX v2 以 Java 25 虚拟线程、Generational ZGC、Netty 4.2 原生传输、Multi-Raft 分片共识与统一 9 列族 RocksDB 重构核心路径，提供 EMQX 风格 SQL 规则引擎、Prometheus 可观测与零中断优雅排水。",
    "hero.ctaStart": "快速开始",
    "hero.ctaGithub": "查看源码",
    "hero.ctaArch": "架构白皮书",
    "stat.runtime": "分代 ZGC + Compact Object Headers + 无 Pinning 虚拟线程",
    "stat.transport": "自动探测 io_uring / Epoll / KQueue / NIO 与零拷贝 ByteBuf",
    "stat.storage": "单实例统一缓存，持久化 MQueue、Session、Retained 与规则",
    "stat.cluster": "ConsensusEngine SPI 分片共识 + K8s dns:// 动态成员发现",
    "features.kicker": "核心架构",
    "features.title": "为百万级连接与亚毫秒级延迟而重构",
    "features.subtitle": "从网络传输、路由索引到存储与集群协议，全链路消除锁竞争与不必要的对象分配。",
    "f1.title": "原生传输与零拷贝扇出",
    "f1.desc": "MQTT / MQTTS / WS / WSS 四端口共享同一组 Netty 4.2 原生 EventLoopGroup；QoS 0 广播采用预编码线帧与引用计数 ByteBuf 零拷贝复用，日志全异步非阻塞。",
    "f2.title": "双层路由与无锁共享订阅",
    "f2.desc": "精确主题走 O(1) 哈希表（单订阅者零集合分配），通配符走懒初始化无正则 Trie；SharedSubscriptionManager 使用不可变快照数组实现读路径零锁零拷贝。",
    "f3.title": "统一 9 列族 RocksDB 引擎",
    "f3.desc": "收敛 9 个列族共享 64 MB LRUCache、WriteBufferManager、Bloom Filter 与 LZ4 压缩；RetainedTopicIndex 消除全表扫描，cf_mqueue 与 cf_session 重启自动恢复。",
    "f4.title": "MQTT 3.1.1 & 5.0 核心对齐",
    "f4.desc": "完整支持 Topic Alias、Receive Maximum 流控、Maximum Packet Size、Will Delay Interval、Subscription Identifier、No Local、Retain As Published、Retain Handling 0/1/2 与消息过期。",
    "f5.title": "Cluster 2.0 多分片共识",
    "f5.desc": "SOFAJRaft Multi-Raft 分片（control / route / session）共享单一 RPC Server 与微批提交；全双工多路复用 RPC、TLV 条带化数据面与 K8s dns:// 租约发现开箱即用。",
    "f6.title": "虚拟线程安全舱壁与云原生运维",
    "f6.desc": "Auth/ACL 快路径零切换 + 虚拟线程 Bulkhead 隔离 + Caffeine 有界缓存 + Lettuce 单连接 MGET；内置 /metrics、/healthz、/readyz、REST API v2 与 DISCONNECT(0x8B) 优雅排水。",
    "arch.kicker": "系统拓扑",
    "arch.title": "控制面与数据面分离的分布式架构",
    "arch.subtitle": "Core 节点承载 Multi-Raft 分片共识，Replicant 节点无状态水平扩容并实时同步增量路由。",
    "arch.p1.title": "Core 共识节点（StatefulSet）",
    "arch.p1.desc": "3 副本组成 Raft 多数派，按域名分片承载路由、会话、保留消息与 SQL 规则（admin.rules）写入，支持微批提交。",
    "arch.p2.title": "Replicant 接入节点（HPA）",
    "arch.p2.desc": "无状态按连接数自动扩缩容，通过全双工多路复用 RPC 拉取增量元数据，配合条带化 TLV 长连接跨节点转发。",
    "arch.p3.title": "统一存储与零停机演进",
    "arch.p3.desc": "支持 STRICT / BALANCED / MEMORY_FIRST 三种耐久性档位，滚动发布时通过 preStop 触发 DISCONNECT(0x8B) 优雅排水。",
    "rules.kicker": "SQL 规则引擎",
    "rules.title": "EMQX 风格 SQL 规则引擎，零反射热编译",
    "rules.subtitle": "通过 REST API v2 或声明式 rules.yaml 下发，自动经 Multi-Raft 同步至全集群并持久化于 cf_admin 列族。",
    "rules.tab.republish": "Republish 告警",
    "rules.tab.kafka": "Kafka 实时流",
    "rules.tab.jdbc": "JDBC 批量入库",
    "rules.tab.webhook": "Webhook 回调",
    "cmp.kicker": "技术对比",
    "cmp.title": "技术选型一览",
    "cmp.subtitle": "在 JVM 生态内带来接近 Erlang/OTP 级别的高并发吞吐与工程可维护性。",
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
    "qs.kicker": "快速开始",
    "qs.title": "一分钟启动你的 JMQX v2 集群",
    "qs.subtitle": "支持 Docker 单机体验、JDK 25 Fat JAR 生产启动与 Kubernetes Core/Replicant 部署。",
    "qs.tab.ops": "探针与排水",
    "docs.kicker": "文档中心",
    "docs.title": "文档与工程清单",
    "docs.subtitle": "所有文档、Kubernetes 清单与 CI 配置均与源码仓库保持同步。",
    "doc1.t": "v2 架构重设计方案",
    "doc1.d": "ADR-01~04、Multi-Raft 与性能路径详解",
    "doc2.t": "部署与运维手册",
    "doc2.d": "生产参数、集群拓扑与常见问题排查",
    "doc3.t": "配置项完整参考",
    "doc3.d": "broker / cluster / retained / rules 配置说明",
    "doc4.t": "集群故障演练手册",
    "doc4.d": "脑裂、断链与 Replicant 恢复演练",
    "doc5.t": "Kubernetes 部署包",
    "doc5.d": "Core StatefulSet、Replicant HPA 与 preStop 排水",
    "doc6.t": "Prometheus & Grafana",
    "doc6.d": "ServiceMonitor 与开箱即用监控大盘 JSON",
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
    "nav.features": "Features",
    "nav.architecture": "Architecture",
    "nav.rules": "SQL Rules",
    "nav.comparison": "Comparison",
    "nav.quickstart": "Quick Start",
    "nav.docs": "Docs",
    "theme.toDark": "Switch to dark theme",
    "theme.toLight": "Switch to light theme",
    "hero.eyebrow": "Java 25 LTS · Netty 4.2 io_uring · MQTT 3.1.1 & 5.0",
    "hero.title1": "Cloud-Native",
    "hero.title2": "Distributed MQTT Broker",
    "hero.lead": "Re-architected on Java 25 Virtual Threads, Generational ZGC, Netty 4.2 native transports, Multi-Raft sharded consensus, and a unified 9-CF RocksDB engine—with an EMQX-style SQL rule engine, Prometheus metrics, and zero-downtime graceful drain.",
    "hero.ctaStart": "Quick Start",
    "hero.ctaGithub": "View Source",
    "hero.ctaArch": "Architecture Doc",
    "stat.runtime": "Generational ZGC + Compact Object Headers + pinning-free Virtual Threads",
    "stat.transport": "Auto io_uring / Epoll / KQueue / NIO with zero-copy ByteBuf fan-out",
    "stat.storage": "Single RocksDB cache persisting MQueue, Session, Retained, and SQL rules",
    "stat.cluster": "ConsensusEngine SPI sharded Raft + K8s dns:// lease discovery",
    "features.kicker": "Core Architecture",
    "features.title": "Engineered for million-scale connections and sub-ms latency",
    "features.subtitle": "Eliminating lock contention and unnecessary allocations across transport, routing, storage, and clustering.",
    "f1.title": "Native Transport & Zero-Copy Fan-Out",
    "f1.desc": "MQTT, MQTTS, WS, and WSS share one Netty 4.2 native EventLoopGroup. QoS 0 broadcasts reuse pre-encoded wire frames and ref-counted ByteBuf slices with async non-blocking logging.",
    "f2.title": "Two-Tier Routing & Lock-Free $share",
    "f2.desc": "O(1) exact topic hash table (zero Set allocation for single subscribers) paired with a lazy zero-regex wildcard Trie and immutable snapshot shared subscription dispatch.",
    "f3.title": "Unified 9-CF RocksDB Engine",
    "f3.desc": "Nine column families share one 64 MB LRUCache, WriteBufferManager, Bloom Filter, and LZ4 compression. RetainedTopicIndex eliminates full scans while cf_mqueue and cf_session survive restarts.",
    "f4.title": "MQTT 3.1.1 & 5.0 Core Alignment",
    "f4.desc": "Topic Alias, Receive Maximum flow control, Maximum Packet Size, Will Delay Interval, Subscription Identifier, No Local, Retain As Published, Retain Handling 0/1/2, and message expiry.",
    "f5.title": "Cluster 2.0 Sharded Consensus",
    "f5.desc": "SOFAJRaft Multi-Raft shards (control / route / session) share one RPC server with micro-batch commits, multiplexed full-duplex RPC, striped TLV transport, and K8s dns:// discovery.",
    "f6.title": "Virtual-Thread Bulkhead & Cloud Ops",
    "f6.desc": "Fast-path Auth/ACL with virtual-thread bulkheads, Caffeine bounded caches, and single-connection Lettuce MGET. Built-in /metrics, /healthz, /readyz, REST API v2, and 0x8B graceful drain.",
    "arch.kicker": "System Topology",
    "arch.title": "Decoupled control and data planes",
    "arch.subtitle": "Stateful Core nodes run Multi-Raft consensus while stateless Replicants scale horizontally with incremental route sync.",
    "arch.p1.title": "Core Consensus Nodes (StatefulSet)",
    "arch.p1.desc": "3 replicas form Raft quorums partitioned across control, route, and session domains with micro-batch commits and replicated admin.rules.",
    "arch.p2.title": "Replicant Edge Nodes (HPA)",
    "arch.p2.desc": "Autoscale purely on connection load using multiplexed RPC metadata streaming and striped TLV peer-to-peer forwarding.",
    "arch.p3.title": "Unified Storage & Zero-Downtime Rollouts",
    "arch.p3.desc": "Choose STRICT, BALANCED, or MEMORY_FIRST durability. Kubernetes preStop hooks trigger paced DISCONNECT(0x8B) draining.",
    "rules.kicker": "SQL Rule Engine",
    "rules.title": "EMQX-style SQL rules, compiled reflection-free",
    "rules.subtitle": "Deploy via REST API v2 or declarative rules.yaml, automatically replicated via Multi-Raft and persisted in cf_admin.",
    "rules.tab.republish": "Republish Alert",
    "rules.tab.kafka": "Kafka Stream",
    "rules.tab.jdbc": "JDBC Batch",
    "rules.tab.webhook": "Webhook",
    "cmp.kicker": "Comparison",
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
    "qs.kicker": "Quick Start",
    "qs.title": "Launch JMQX v2 in one minute",
    "qs.subtitle": "Run locally with Docker, package a JDK 25 Fat JAR, or deploy Core/Replicant clusters on Kubernetes.",
    "qs.tab.ops": "Probes & Drain",
    "docs.kicker": "Documentation",
    "docs.title": "Docs & deployment manifests",
    "docs.subtitle": "All guides, Kubernetes manifests, and CI workflows live directly alongside the source code.",
    "doc1.t": "v2 Architecture Blueprint",
    "doc1.d": "ADR-01..04, Multi-Raft shards, and hot-path design",
    "doc2.t": "Deployment & Operations",
    "doc2.d": "Production tuning, topology, and troubleshooting",
    "doc3.t": "Configuration Reference",
    "doc3.d": "Complete broker, cluster, retained, and rules keys",
    "doc4.t": "Cluster Failure Drill",
    "doc4.d": "Split-brain, network drop, and Replicant recovery",
    "doc5.t": "Kubernetes Pack",
    "doc5.d": "Core StatefulSet, Replicant HPA, and preStop drain",
    "doc6.t": "Prometheus & Grafana",
    "doc6.d": "ServiceMonitor and ready-to-import dashboard JSON",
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
}

applyLang(currentLang);
document.getElementById("lang-toggle")?.addEventListener("click", () => {
  const next = currentLang === "zh-CN" ? "en-US" : "zh-CN";
  applyLang(next);
  try { localStorage.setItem("jmqx-site-lang", next); } catch {}
});

// 2. Two-state dark/light/system theme toggle (strictly follows dark-mode-toggle guide)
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

// 3. Responsive Navbar (collapses to native popover only when row overflows)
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

// Close mobile popover when clicking an in-page link
siteMenu?.addEventListener("click", (event) => {
  const link = event.target.closest("a");
  if (!link || header?.classList.contains("is-wide")) return;
  if (siteMenu.matches(":popover-open") && typeof siteMenu.hidePopover === "function") {
    try { siteMenu.hidePopover(); } catch {}
  }
});

// Track active section in navbar using aria-current="location"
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
