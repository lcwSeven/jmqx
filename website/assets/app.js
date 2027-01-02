// JMQX Official Homepage — Plain-language product site enhancer (zero build step)

if (!Object.hasOwn(HTMLElement.prototype, "popover")) {
  import("https://unpkg.com/@oddbird/popover-polyfill@latest/dist/popover.min.js").catch(() => {});
}

const I18N = {
  "zh-CN": {
    "page.title": "JMQX — 开源、高性能的 Java 物联网消息服务器",
    "skip": "跳转到正文",
    "nav.menu": "菜单",
    "nav.what": "简介",
    "nav.why": "为什么选 JMQX",
    "nav.cases": "应用场景",
    "nav.start": "快速上手",
    "nav.download": "下载",
    "nav.docs": "文档",
    "nav.cta": "立即开始",
    "theme.toDark": "切换到深色主题",
    "theme.toLight": "切换到浅色主题",
    "hero.tag": "v1.2.0",
    "hero.pill": "Java SPI 插件扩展、官方 Helm Chart 与 OpenAPI 3.0.3 →",
    "ribbon.label": "无缝配合主流技术栈",
    "hero.title1": "面向海量物联网设备的",
    "hero.title2": "实时消息与数据枢纽",
    "hero.lead": "JMQX 是一款开源的 Java 分布式物联网消息服务器（MQTT Broker）。帮你把汽车、工厂设备、传感器与手机 App 稳定接入云端，实时收发消息，并把数据轻松流转到数据库和业务系统。",
    "hero.ctaStart": "1 分钟快速开始",
    "hero.ctaDownload": "下载 v1.2.0",
    "hero.ctaDocs": "阅读官方文档",
    "hero.ctaGithub": "GitHub 源码",
    "flow.title": "设备 → JMQX 消息中心 → 业务系统",
    "flow.pause": "暂停动画",
    "flow.play": "播放动画",
    "svg.d1t": "网联汽车",
    "svg.d1s": "位置、车况实时上报",
    "svg.d2t": "工厂设备与传感器",
    "svg.d2s": "温度、电量、运行状态",
    "svg.d3t": "智能家居 & 手机 App",
    "svg.d3s": "远程控制与实时推送",
    "svg.core1": "高性能物联网消息中心",
    "svg.core2": "稳定接入 · 实时分发",
    "svg.core3": "断网暂存 · 规则过滤",
    "svg.core4": "随时加机器扩容 · 升级不断线",
    "svg.s1t": "消息队列",
    "svg.s1s": "Kafka / RocketMQ",
    "svg.s2t": "业务数据库",
    "svg.s2s": "MySQL / PostgreSQL",
    "svg.s3t": "业务接口与告警",
    "svg.s3s": "Webhook / 监控大盘",
    "stat1.v": "纯 Java 开源",
    "stat1.l": "Java 团队零学习门槛，轻松二开",
    "stat2.v": "海量设备在线",
    "stat2.l": "高并发、低延迟、省服务器成本",
    "stat3.v": "断网重启不丢",
    "stat3.l": "消息与订阅自动保存，上线即补发",
    "stat4.v": "自带网页后台",
    "stat4.l": "看设备、配权限、管规则一目了然",
    "what.kicker": "JMQX 是做什么的",
    "what.title": "专门解决物联网接入的三件麻烦事",
    "what.subtitle": "你只需要关注自己的业务逻辑，设备连接、消息收发和数据流转全部交给 JMQX。",
    "p1.t": "设备连不上、扛不住高并发？",
    "p1.d": "专为海量长连接设计，不管是几万台传感器还是上百万辆汽车同时在线，都能稳定保持连接、秒级收发消息。",
    "p2.t": "弱网断线、服务重启怕丢数据？",
    "p2.d": "设备进隧道断网或服务器发版重启时，重要消息与订阅关系自动保存；网络一恢复立刻补发，不漏关键事件。",
    "p3.t": "设备数据难对接后端系统？",
    "p3.d": "不用自己写一堆胶水代码来回转发，直接在后台配置规则，设备数据自动流入 Kafka、数据库或回调你的接口。",
    "why.kicker": "为什么选择 JMQX",
    "why.title": "6 个理由，让你的团队更省心",
    "why.subtitle": "既有媲美商业级产品的性能与功能，又保留 Java 生态最亲切的上手与维护体验。",
    "w1.t": "Java 团队零门槛与 SPI 插件扩展",
    "w1.d": "纯 Java 编写，内置零依赖 SPI 扩展接口，无需学习小众语言就能快速运行、排查问题并按需定制功能。",
    "w2.t": "高吞吐、低延迟架构",
    "w2.d": "基于新一代 Java 平台全面重构，吞吐高、延迟低、内存省，用更少的服务器支撑更多设备在线。",
    "w3.t": "写句 SQL，轻松过滤转发数据",
    "w3.d": "内置规则引擎，像查数据库一样筛选超温、故障等异常消息，一键发告警或批量写入业务库，改完立即生效。",
    "w4.t": "随时加机器扩容，升级不断线",
    "w4.d": "业务涨了直接多起几台节点就能分担连接；发版维护时会自动把在线设备平稳迁到其他机器，尽量不影响用户体验。",
    "w5.t": "安全管控开箱即用",
    "w5.d": "支持内置账号管理、数据库、Redis、HTTP 接口鉴权和黑名单，精准控制每台设备能连谁、能发哪些消息。",
    "w6.t": "自带网页控制台、日志追踪与监控",
    "w6.d": "启动后打开浏览器即可查看在线设备、实时追踪设备消息、配置安全规则、查看节点状态并对接监控大盘。",
    "cases.kicker": "应用场景",
    "cases.title": "哪些业务适合使用 JMQX？",
    "cases.subtitle": "凡是需要“海量设备稳定联网 + 消息实时送达”的场景，JMQX 都能派上用场。",
    "uc1.t": "车联网与出行",
    "uc1.d": "车辆位置、电池与车况高频上报，弱网环境自动补传，支持远程控车与状态实时查询。",
    "uc2.t": "工业与智慧工厂",
    "uc2.d": "集中采集产线设备数据，异常温度或故障秒级触发告警，同时自动批量写入数据库做报表分析。",
    "uc3.t": "智能家居与新能源",
    "uc3.d": "统一接入家电、充电桩、光伏电表与智能门锁，让手机 App 随时查看状态并低延迟下发指令。",
    "uc4.t": "Web 与 App 实时推送",
    "uc4.d": "原生支持浏览器 WebSocket 连接，轻松实现网页监控大屏、订单状态推送与实时通知。",
    "cmp.kicker": "选型参考",
    "cmp.title": "什么时候该选 JMQX？",
    "cmp.subtitle": "从团队效率与业务落地视角，一眼看清差异。",
    "cmp.caption": "业务视角选型对比",
    "cmp.col.dim": "你最关心的点",
    "cmp.col.erlang": "Erlang 系分布式 Broker",
    "cmp.col.legacy": "传统开源 Java 方案",
    "cmp.r1.k": "Java 团队上手与定制",
    "cmp.r1.a": "极低门槛，Java 团队直接维护和二开",
    "cmp.r1.b": "基于 Erlang，Java 团队深度定制门槛较高",
    "cmp.r1.c": "上手容易，但高并发能力有限",
    "cmp.r2.k": "高并发与响应速度",
    "cmp.r2.a": "新一代 Java 架构，专为高并发长连接与低延迟打造",
    "cmp.r2.b": "在大规模并发场景下经过充分验证",
    "cmp.r2.c": "适合中小规模，连接上去容易抖动",
    "cmp.r3.k": "数据处理与系统对接",
    "cmp.r3.a": "自带 SQL 规则引擎，直连 Kafka / DB / Webhook",
    "cmp.r3.b": "生态丰富，部分高级企业特性通常需要商业授权",
    "cmp.r3.c": "基本只做转发，通常要自己再写消费者",
    "cmp.r4.k": "扩容与日常运维",
    "cmp.r4.a": "开源自带分布式集群、网页后台与平滑升级",
    "cmp.r4.b": "集群与运维体系成熟完善",
    "cmp.r4.c": "大多单机为主，集群和监控需要自己拼装",
    "new.kicker": "版本亮点 · V1.2.0",
    "new.title": "为真实生产团队准备就绪",
    "new.subtitle": "v1.2.0 的每一项新增能力，都让 JMQX 更好扩展、更好部署、更好排查、更放心上线。",
    "new.c1.t": "Java SPI 插件扩展",
    "new.c1.d": "通过标准 Java 接口快速挂载自定义事件钩子、消息桥接与规则目标，仓库自带可运行示例工程。",
    "new.c2.t": "官方 Helm Chart 与多架构镜像",
    "new.c2.d": "一条命令部署到 Kubernetes，内置弹性扩缩容、非特权容器安全基线与开箱即用的多架构镜像。",
    "new.c3.t": "日志追踪与 OpenAPI 3.0.3",
    "new.c3.d": "在网页后台按设备或主题实时追踪消息流转，并通过标准化 REST API 轻松对接自动化运维。",
    "new.c4.t": "可靠性验证与持续基准测试",
    "new.c4.d": "覆盖重启无损恢复、3 节点故障切换与 221 项自动化测试，并持续追踪关键路径性能基线。",
    "new.readMore": "查看指南 →",
    "start.kicker": "快速上手",
    "start.title": "3 步把 JMQX 跑起来",
    "start.subtitle": "不用折腾复杂的依赖环境，一分钟就能体验完整的消息服务器与网页后台。",
    "st1.t": "启动服务",
    "st1.d": "在下方选择你习惯的方式——Docker、Compose、Helm 或发行包 JAR，一条命令即可启动。",
    "st2.t": "打开网页后台",
    "st2.d": "浏览器访问 http://127.0.0.1:18081/admin/ 管理设备与规则（管理员密码在首次启动时随机生成并打印在日志中）。",
    "st3.t": "查阅完整文档",
    "st3.d": "去官方文档站获取 Java / Python / JS 接入示例、SPI 插件、集群部署、监控告警与性能调优手册。",
    "start.tabsAria": "选择安装方式",
    "start.tab.docker": "Docker",
    "start.tab.compose": "Docker Compose",
    "start.tab.helm": "Helm (K8s)",
    "start.tab.jar": "发行包 JAR",
    "start.cap.docker": "直接拉取并运行预构建多架构镜像（同时支持 amd64 与 arm64）。",
    "start.codeTitle.docker": "Docker 一键启动",
    "start.cap.compose": "一键拉起 JMQX + Prometheus（:9090）+ 预置 Grafana 监控大盘（:3000）。",
    "start.codeTitle.compose": "Docker Compose + 监控面板",
    "start.cap.helm": "使用官方 OCI Helm Chart 在 Kubernetes 上快速部署生产集群。",
    "start.codeTitle.helm": "Helm Chart (OCI)",
    "start.cap.jar": "下载预编译发行包并使用 Java 25 LTS 直接运行。",
    "start.codeTitle.jar": "GitHub Release 发行包",
    "link.release": "下载 v1.2.0（GitHub Release）",
    "link.dl": "下载与获取",
    "link.qs": "查看完整快速开始",
    "link.sdk": "Java / Python / JS 接入示例",
    "link.spi": "SPI 插件扩展",
    "link.helm": "Helm & Kubernetes",
    "link.dep": "集群部署与运维",
    "link.bp": "性能调优与最佳实践",
    "cta.title": "用最熟悉的 Java，轻松驾驭海量物联网连接",
    "cta.desc": "想了解协议细节、集群架构、安全配置或生产最佳实践？一切都在为你准备好的官方文档里。",
    "cta.docs": "进入官方文档",
    "cta.star": "Star on GitHub",
    "footer.desc": "开源的 Java 分布式物联网消息服务器（MQTT Broker），简单好用、高性能、可随时水平扩展。",
    "footer.c1": "了解 JMQX",
    "footer.c2": "官方文档",
    "footer.c3": "项目与社区",
    "footer.releases": "GitHub Releases 下载",
    "footer.sub": "开源 Java 物联网消息服务器",
    "doc.download": "下载与获取",
    "doc.changelog": "更新日志",
    "doc.changelogHref": "https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.zh-CN.md",
    "doc.quickstart": "安装与快速启动",
    "doc.sdk": "客户端接入示例",
    "doc.features": "功能特性手册",
    "doc.spi": "SPI 插件扩展",
    "doc.helm": "Helm & Kubernetes",
    "doc.deployment": "部署与运维",
    "doc.bestPractices": "最佳实践",
    "doc.config": "配置参考",
    "doc.openapi": "OpenAPI 3.0 规范",
    "doc.arch": "架构设计白皮书",
    "doc.helmChart": "Helm Chart 源码",
    "btn.copy": "复制",
    "btn.copied": "已复制",
    "label.langNext": "EN",
    "cmp.label3": "Erlang 系分布式 Broker",
    "cmp.label4": "传统开源 Java 方案"
  },
  "en-US": {
    "page.title": "JMQX — Open-Source, High-Performance Java IoT Messaging Server",
    "skip": "Skip to main content",
    "nav.menu": "Menu",
    "nav.what": "Overview",
    "nav.why": "Why JMQX",
    "nav.cases": "Use Cases",
    "nav.start": "Quick Start",
    "nav.download": "Download",
    "nav.docs": "Docs",
    "nav.cta": "Get Started",
    "theme.toDark": "Switch to dark theme",
    "theme.toLight": "Switch to light theme",
    "hero.tag": "v1.2.0",
    "hero.pill": "Java SPI Plugins, Official Helm Chart & OpenAPI 3.0.3 →",
    "ribbon.label": "Works seamlessly with",
    "hero.title1": "Real-Time Messaging & Data Hub",
    "hero.title2": "for Massive IoT Fleets",
    "hero.lead": "JMQX is an open-source distributed MQTT broker written in Java. Connect cars, factory machines, sensors, and mobile apps to the cloud, deliver messages in real time, and route data cleanly to your databases and backend services.",
    "hero.ctaStart": "Start in 1 Minute",
    "hero.ctaDownload": "Download v1.2.0",
    "hero.ctaDocs": "Read the Docs",
    "hero.ctaGithub": "GitHub",
    "flow.title": "Devices → JMQX Hub → Your Business Systems",
    "flow.pause": "Pause",
    "flow.play": "Play",
    "svg.d1t": "Connected Cars",
    "svg.d1s": "Live location & diagnostics",
    "svg.d2t": "Factory & Sensors",
    "svg.d2s": "Temp, power & status",
    "svg.d3t": "Smart Home & Apps",
    "svg.d3s": "Remote control & push",
    "svg.core1": "IoT Messaging Hub",
    "svg.core2": "Reliable Connect · Fast Delivery",
    "svg.core3": "Offline Queue · Smart Routing",
    "svg.core4": "Scale Out Anytime · Zero-Downtime",
    "svg.s1t": "Message Queues",
    "svg.s1s": "Kafka / RocketMQ",
    "svg.s2t": "Databases",
    "svg.s2s": "MySQL / PostgreSQL",
    "svg.s3t": "APIs & Alerts",
    "svg.s3s": "Webhook / Dashboards",
    "stat1.v": "Pure Java OSS",
    "stat1.l": "Easy for Java teams to adopt and extend",
    "stat2.v": "Massive Scale",
    "stat2.l": "High throughput, low latency, lower cost",
    "stat3.v": "Never Lose Data",
    "stat3.l": "Saves offline messages & subscriptions",
    "stat4.v": "Built-in Console",
    "stat4.l": "Manage devices, rules & auth visually",
    "what.kicker": "WHAT JMQX DOES",
    "what.title": "Solves the 3 Hardest Parts of IoT Connectivity",
    "what.subtitle": "Focus on your product logic — let JMQX handle device connections, reliable messaging, and data delivery.",
    "p1.t": "Struggling with massive device connections?",
    "p1.d": "Purpose-built for huge numbers of persistent connections, keeping tens of thousands to millions of devices online and responsive.",
    "p2.t": "Worried about drops during weak networks or restarts?",
    "p2.d": "Important messages and subscriptions are automatically saved while devices are offline or servers restart, then delivered once back online.",
    "p3.t": "Tired of writing glue code to forward data?",
    "p3.d": "Configure simple rules right in the console to send filtered device data straight to Kafka, SQL databases, or your HTTP APIs.",
    "why.kicker": "WHY CHOOSE JMQX",
    "why.title": "6 Reasons Your Team Will Love It",
    "why.subtitle": "Enterprise-grade performance and reliability with the familiarity and productivity of the Java ecosystem.",
    "w1.t": "Zero Learning Curve & Java SPI Plugins",
    "w1.d": "Written cleanly in Java with zero-dependency SPI extension points, so your team can run, debug, and extend it without learning a niche language.",
    "w2.t": "Built for Massive Throughput",
    "w2.d": "Re-architected on the latest Java platform for high throughput, low latency, and efficient memory usage.",
    "w3.t": "Route Data with Simple SQL",
    "w3.d": "Write database-style SQL rules to filter anomalies, trigger alerts, and batch-insert records with instant hot reload.",
    "w4.t": "Scale Out & Upgrade Without Downtime",
    "w4.d": "Add nodes as your fleet grows. Rolling upgrades smoothly migrate live connections instead of knocking devices offline.",
    "w5.t": "Security Built In",
    "w5.d": "Authenticate and authorize devices with built-in users, databases, Redis, HTTP APIs, and instant blacklists.",
    "w6.t": "Visual Console, Log Tracing & Monitoring",
    "w6.d": "Inspect online clients, trace live device traffic, manage rules, monitor node health, and export metrics right out of the box.",
    "cases.kicker": "USE CASES",
    "cases.title": "Where JMQX Fits Best",
    "cases.subtitle": "Any product that needs reliable, real-time communication with lots of connected devices.",
    "uc1.t": "Connected Vehicles",
    "uc1.d": "Stream GPS and vehicle telemetry, survive tunnel disconnects, and deliver remote commands reliably.",
    "uc2.t": "Smart Manufacturing",
    "uc2.d": "Collect high-frequency factory sensor data, trigger instant fault alerts, and batch-store history for analytics.",
    "uc3.t": "Smart Home & Energy",
    "uc3.d": "Connect appliances, EV chargers, solar meters, and locks with responsive mobile app control.",
    "uc4.t": "Web & App Realtime Push",
    "uc4.d": "Native WebSocket support makes live dashboards, order updates, and notifications effortless.",
    "cmp.kicker": "COMPARISON",
    "cmp.title": "When Should You Pick JMQX?",
    "cmp.subtitle": "A straightforward look from a team productivity and business perspective.",
    "cmp.caption": "Business-level comparison",
    "cmp.col.dim": "What Matters Most",
    "cmp.col.erlang": "Erlang Distributed Brokers",
    "cmp.col.legacy": "Traditional Java OSS",
    "cmp.r1.k": "Java Team Adoption",
    "cmp.r1.a": "Effortless to understand, operate, and extend in Java",
    "cmp.r1.b": "Erlang-based; steeper learning curve for Java teams to customize",
    "cmp.r1.c": "Easy to start, limited under heavy scale",
    "cmp.r2.k": "Scale & Latency",
    "cmp.r2.a": "Cloud-native Java architecture built for massive concurrency and low latency",
    "cmp.r2.b": "Battle-tested at large scale with strong concurrency",
    "cmp.r2.c": "Best for small-to-medium fleets",
    "cmp.r3.k": "Data Integration",
    "cmp.r3.a": "Built-in SQL rules for Kafka, DB, and Webhooks",
    "cmp.r3.b": "Rich feature set; some advanced connectors require commercial licenses",
    "cmp.r3.c": "Basic forwarding; custom consumers needed",
    "cmp.r4.k": "Clustering & Ops",
    "cmp.r4.a": "Built-in clustering, console, and smooth upgrades",
    "cmp.r4.b": "Mature clustering and operational tooling",
    "cmp.r4.c": "Often single-node; DIY clustering & monitoring",
    "new.kicker": "RELEASE HIGHLIGHTS · V1.2.0",
    "new.title": "Built Ready for Real Production Teams",
    "new.subtitle": "Everything new in v1.2.0 makes JMQX easier to extend, deploy, inspect, and trust in production.",
    "new.c1.t": "Java SPI Extensions",
    "new.c1.d": "Plug in custom lifecycle hooks, bridges, and rule destinations with a lightweight example project included.",
    "new.c2.t": "Official Helm Chart & GHCR",
    "new.c2.d": "One-command Kubernetes install with autoscaling, safe non-root containers, and multi-arch images ready to pull.",
    "new.c3.t": "Log Tracing & OpenAPI 3.0.3",
    "new.c3.d": "Trace messages by device or topic directly from the console and automate ops with documented REST endpoints.",
    "new.c4.t": "Verified Reliability & Benchmarks",
    "new.c4.d": "Automated restart recovery, 3-node failover tests, 221 passing checks, and continuous benchmark tracking.",
    "new.readMore": "Explore guide →",
    "start.kicker": "GET STARTED",
    "start.title": "Up and Running in 3 Steps",
    "start.subtitle": "No complicated setup — try the full broker and web console in under a minute.",
    "st1.t": "Start the Server",
    "st1.d": "Pick your preferred install option below — Docker, Compose, Helm, or the pre-built JAR.",
    "st2.t": "Open the Console",
    "st2.d": "Visit http://127.0.0.1:18081/admin/ to manage devices and rules (the admin password is generated on first start and printed in the log).",
    "st3.t": "Explore the Docs",
    "st3.d": "Follow our step-by-step guides for Java/Python/JS SDKs, SPI plugins, clustering, monitoring, and tuning.",
    "start.tabsAria": "Installation methods",
    "start.tab.docker": "Docker",
    "start.tab.compose": "Docker Compose",
    "start.tab.helm": "Helm (K8s)",
    "start.tab.jar": "Release JAR",
    "start.cap.docker": "Pull and start the pre-built multi-architecture image directly (amd64 & arm64).",
    "start.codeTitle.docker": "Docker Quick Start",
    "start.cap.compose": "Launch JMQX together with Prometheus (:9090) and pre-built Grafana dashboards (:3000).",
    "start.codeTitle.compose": "Docker Compose + Monitoring",
    "start.cap.helm": "Deploy a production cluster to Kubernetes using the official OCI Helm chart.",
    "start.codeTitle.helm": "Helm Chart (OCI)",
    "start.cap.jar": "Download the release archive and run directly with Java 25 LTS.",
    "start.codeTitle.jar": "GitHub Release JAR",
    "link.release": "Download v1.2.0 (GitHub Release)",
    "link.dl": "Download & Install",
    "link.qs": "Full Quick Start Guide",
    "link.sdk": "Java / Python / JS Examples",
    "link.spi": "SPI Plugins",
    "link.helm": "Helm & Kubernetes",
    "link.dep": "Deployment & Ops",
    "link.bp": "Best Practices",
    "cta.title": "Master Millions of IoT Connections with Java",
    "cta.desc": "Ready for protocol details, clustering, security setup, and tuning? Everything is waiting in the official docs.",
    "cta.docs": "Explore Official Docs",
    "cta.star": "Star on GitHub",
    "footer.desc": "Open-source distributed MQTT broker built in Java — simple to use, fast, and horizontally scalable.",
    "footer.c1": "Discover",
    "footer.c2": "Documentation",
    "footer.c3": "Community",
    "footer.releases": "GitHub Releases",
    "footer.sub": "Open-source Java IoT Messaging Server",
    "doc.download": "Download JMQX",
    "doc.changelog": "Changelog",
    "doc.changelogHref": "https://github.com/lcwSeven/jmqx/blob/master/CHANGELOG.md",
    "doc.quickstart": "Quick Start",
    "doc.sdk": "Client SDK Examples",
    "doc.features": "Features Guide",
    "doc.spi": "SPI Plugins",
    "doc.helm": "Helm & Kubernetes",
    "doc.deployment": "Deployment & Ops",
    "doc.bestPractices": "Best Practices",
    "doc.config": "Configuration Ref",
    "doc.openapi": "OpenAPI 3.0 Spec",
    "doc.arch": "Architecture Blueprint",
    "doc.helmChart": "Helm Chart Source",
    "btn.copy": "Copy",
    "btn.copied": "Copied",
    "label.langNext": "中文",
    "cmp.label3": "Erlang Distributed Brokers",
    "cmp.label4": "Traditional Java OSS"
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

// 1. Bilingual i18n (HTML + SVG text nodes, English default)
function normalizeLangParam(val) {
  if (!val) return null;
  const lower = val.toLowerCase();
  if (lower === "zh" || lower === "zh-cn") return "zh-CN";
  if (lower === "en" || lower === "en-us") return "en-US";
  return null;
}

let currentLang = "en-US";
try {
  const queryLang = normalizeLangParam(new URLSearchParams(window.location.search).get("lang"));
  if (queryLang) {
    currentLang = queryLang;
    localStorage.setItem("jmqx-site-lang", queryLang);
  } else {
    const saved = localStorage.getItem("jmqx-site-lang");
    if (saved === "zh-CN" || saved === "en-US") currentLang = saved;
  }
} catch {}

const showcase = document.getElementById("hero-showcase");
const motionToggleBtn = document.getElementById("flow-motion-toggle");

function updateMotionButtonLabel() {
  if (!motionToggleBtn || !showcase) return;
  const dict = I18N[currentLang] || I18N["en-US"];
  motionToggleBtn.textContent = showcase.classList.contains("is-paused") ? dict["flow.play"] : dict["flow.pause"];
}

function applyLang(lang) {
  currentLang = lang;
  const dict = I18N[lang] || I18N["en-US"];
  document.documentElement.lang = lang === "zh-CN" ? "zh-CN" : "en";
  document.title = dict["page.title"];
  document.querySelectorAll("[data-i18n]").forEach((el) => {
    const key = el.getAttribute("data-i18n");
    if (dict[key]) el.textContent = dict[key];
  });
  // Links whose target depends on the language (e.g. the changelog).
  document.querySelectorAll("[data-i18n-href]").forEach((el) => {
    const key = el.getAttribute("data-i18n-href");
    if (dict[key]) el.setAttribute("href", dict[key]);
  });
  document.querySelectorAll("[data-i18n-aria]").forEach((el) => {
    const key = el.getAttribute("data-i18n-aria");
    if (dict[key]) el.setAttribute("aria-label", dict[key]);
  });
  document.querySelectorAll("[data-svg-i18n]").forEach((el) => {
    const key = el.getAttribute("data-svg-i18n");
    if (dict[key]) el.textContent = dict[key];
  });
  const langLabel = document.getElementById("lang-label");
  if (langLabel) langLabel.textContent = dict["label.langNext"];

  const table = document.getElementById("comparison-table");
  if (table) {
    table.style.setProperty("--label-2", '"JMQX"');
    table.style.setProperty("--label-3", JSON.stringify(dict["cmp.label3"]));
    table.style.setProperty("--label-4", JSON.stringify(dict["cmp.label4"]));
  }
  updateMotionButtonLabel();
}

applyLang(currentLang);
document.getElementById("lang-toggle")?.addEventListener("click", () => {
  const next = currentLang === "en-US" ? "zh-CN" : "en-US";
  applyLang(next);
  try { localStorage.setItem("jmqx-site-lang", next); } catch {}
});

window.addEventListener("storage", (e) => {
  if (e.key === "jmqx-site-lang" && (e.newValue === "zh-CN" || e.newValue === "en-US")) {
    applyLang(e.newValue);
  }
});

motionToggleBtn?.addEventListener("click", () => {
  if (!showcase) return;
  showcase.classList.toggle("is-paused");
  updateMotionButtonLabel();
});

// 2. Two-state dark/light/system theme toggle
const colorSchemeMeta = document.querySelector('meta[name="color-scheme"]');
const osDarkQuery = window.matchMedia("(prefers-color-scheme: dark)");

function getRenderedScheme() {
  const val = colorSchemeMeta?.content;
  if (val === "dark" || val === "light") return val;
  return osDarkQuery.matches ? "dark" : "light";
}

function setColorSchemeMeta(stored) {
  if (!colorSchemeMeta) return;
  colorSchemeMeta.content = stored === "dark" || stored === "light" ? stored : "light dark";
}

document.getElementById("theme-toggle")?.addEventListener("click", () => {
  const target = getRenderedScheme() === "dark" ? "light" : "dark";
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

window.addEventListener("storage", (e) => {
  if (e.key === "color-scheme") setColorSchemeMeta(e.newValue);
});

// 3. Responsive Navbar
const header = document.getElementById("site-header");
const headerInner = header?.querySelector(".header-inner");
const siteMenu = document.getElementById("site-menu");
let lastHeaderWidth = 0;

function syncNavbarLayout() {
  if (!header || !headerInner || !siteMenu) return;
  const wasOpen = !header.classList.contains("is-wide") && siteMenu.matches(":popover-open");
  header.classList.add("is-measuring", "is-wide");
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
    if (header.classList.contains("is-wide") || width > lastHeaderWidth || !headerEntry) {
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
const trackedSections = navLinks.map((l) => document.querySelector(l.getAttribute("href"))).filter(Boolean);
if (trackedSections.length && "IntersectionObserver" in window) {
  const io = new IntersectionObserver((entries) => {
    const vis = entries.filter((e) => e.isIntersecting).sort((a, b) => b.intersectionRatio - a.intersectionRatio)[0];
    if (!vis) return;
    const id = `#${vis.target.id}`;
    navLinks.forEach((l) => {
      if (l.getAttribute("href") === id) l.setAttribute("aria-current", "location");
      else l.removeAttribute("aria-current");
    });
  }, { rootMargin: "-20% 0px -60% 0px", threshold: [0.1, 0.4, 0.7] });
  trackedSections.forEach((s) => io.observe(s));
}

// 4. Accessible Quick-Start Tabs (with arrow-key fallback & beforematch sync)
document.querySelectorAll("[data-tabs]").forEach((root) => {
  const tabs = Array.from(root.querySelectorAll('[role="tab"]'));
  const panels = tabs
    .map((tab) => root.querySelector(`[role="tabpanel"][aria-labelledby="${tab.id}"]`))
    .filter(Boolean);
  if (!tabs.length || tabs.length !== panels.length) return;

  function selectTab(targetTab, { moveFocus = false } = {}) {
    tabs.forEach((tab, idx) => {
      const active = tab === targetTab;
      tab.setAttribute("aria-selected", String(active));
      tab.tabIndex = active ? 0 : -1;
      tab.toggleAttribute("focusgroupstart", active);
      const panel = panels[idx];
      if (active) {
        panel.hidden = false;
        panel.tabIndex = 0;
      } else {
        panel.hidden = "until-found";
        panel.removeAttribute("tabindex");
      }
    });
    targetTab.scrollIntoView({ block: "nearest", inline: "nearest" });
    if (moveFocus) targetTab.focus();
  }

  tabs.forEach((tab, idx) => {
    tab.addEventListener("click", () => selectTab(tab));
    tab.addEventListener("keydown", (event) => {
      let nextIdx = -1;
      if (event.key === "ArrowRight") nextIdx = (idx + 1) % tabs.length;
      else if (event.key === "ArrowLeft") nextIdx = (idx - 1 + tabs.length) % tabs.length;
      else if (event.key === "Home") nextIdx = 0;
      else if (event.key === "End") nextIdx = tabs.length - 1;
      if (nextIdx >= 0) {
        event.preventDefault();
        selectTab(tabs[nextIdx], { moveFocus: true });
      }
    });
    panels[idx].addEventListener("beforematch", () => selectTab(tab));
  });
});

// 5. Copy button
document.querySelectorAll("[data-copy]").forEach((btn) => {
  btn.addEventListener("click", async () => {
    const code = btn.closest(".code-block")?.querySelector("code");
    if (!code) return;
    const dict = I18N[currentLang] || I18N["en-US"];
    try {
      await navigator.clipboard.writeText(code.textContent);
      btn.textContent = dict["btn.copied"];
      announce(dict["btn.copied"]);
      setTimeout(() => { btn.textContent = (I18N[currentLang] || I18N["en-US"])["btn.copy"]; }, 1500);
    } catch {
      announce("Copy failed");
    }
  });
});
