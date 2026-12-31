export const TUNING_CHAPTERS = [
  {
    id: "best-practices",
    group: "性能调优与配置参考",
    title: "性能调优、容量规划与压测指南",
    breadcrumb: "性能调优与配置参考 / Tuning & Benchmark",
    lead: "涵盖 JVM / Linux 内核调优、主题与安全链路最佳实践、容量参考规格，以及内置 Netty 4.2 压测工具 jmqx-bench 的全部 16 个参数说明。",
    source: "jmqx-bench/src/main/java/com/jmqx/bench/JmqxBenchApplication.java",
    html: `
<h2 id="bp-sizing">单节点容量规划参考（JDK 25 + ZGC + Compact Headers）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>目标规模（长连接）</th><th>推荐角色与耐久性</th><th>CPU / 内存</th><th>关键 JVM / OS 参数</th></tr></thead>
    <tbody>
      <tr><td>100k 连接</td><td>Core 或 Replicant（<code>balanced</code>）</td><td>4C / 8GB</td><td><code>-Xms4g -Xmx4g -XX:+UseZGC</code></td></tr>
      <tr><td>300k 连接</td><td>Replicant（<code>memory_first</code>）</td><td>8C / 16GB</td><td><code>-Xms8g -Xmx8g -XX:+UseZGC -XX:+UseCompactObjectHeaders</code></td></tr>
      <tr><td>1M+ 连接</td><td>3 Core + N Replicant 集群</td><td>每节点 8~16C / 16~32GB</td><td>开启 <code>io_uring</code> / <code>epoll</code> + <code>nofile=2097152</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="bp-linux">Linux 内核参数与文件句柄</h2>
<div class="code-block">
  <div class="code-head"><span>/etc/sysctl.d/99-jmqx.conf</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>fs.file-max = 2097152
fs.nr_open = 2097152
net.core.somaxconn = 65535
net.ipv4.tcp_max_syn_backlog = 65535
net.ipv4.ip_local_port_range = 1024 65535
net.ipv4.tcp_tw_reuse = 1
net.ipv4.tcp_fin_timeout = 15
net.core.rmem_max = 16777216
net.core.wmem_max = 16777216</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>/etc/security/limits.d/jmqx.conf</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>* soft nofile 2097152
* hard nofile 2097152</code></pre>
</div>

<h2 id="bp-guidelines">生产最佳实践清单</h2>
<ul>
  <li><strong>主题设计</strong>：尽量使用精确主题（命中 Tier 1 O(1) 哈希表，零 Set 分配），避免根级 <code>#</code> 订阅与过深层级通配符；高频周期上报开启 MQTT 5.0 <code>Topic Alias</code>。</li>
  <li><strong>Auth / ACL 防雪崩</strong>：责任链按“高命中低延迟 → 低命中外部源”排序；合理配置 Caffeine TTL 与容量，外部 HTTP 必设超时与限流。</li>
  <li><strong>规则引擎隔离</strong>：慢速外部 Sink（Webhook/JDBC）不要与关键 Republish 共用同一条规则；监控 <code>dropped</code> / <code>deadLetter</code> 并及时扩容下游。</li>
  <li><strong>Retained 治理</strong>：生产务必限制 <code>maxEntries</code>、<code>maxBytes</code> 与 <code>maxPayloadBytes</code>，默认使用 <code>evict_lru</code>。</li>
  <li><strong>Multi-Raft 调优</strong>：默认 <code>routeShards=4</code> / <code>sessionShards=4</code>，高写入集群可按 Core CPU 核数升至 <code>8</code>；Core 挂载独立低延迟 SSD。</li>
</ul>

<h2 id="bp-bench"><code>jmqx-bench</code> 完整 CLI 参数表</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>参数</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>--host</code></td><td><code>127.0.0.1</code></td><td>目标 Broker 主机地址</td></tr>
      <tr><td><code>--port</code></td><td><code>1883</code></td><td>目标 Broker 端口</td></tr>
      <tr><td><code>--clients</code></td><td><code>10000</code></td><td>并发客户端总数</td></tr>
      <tr><td><code>--connectRate</code></td><td><code>2000</code></td><td>每秒发起 CONNECT 速率上限</td></tr>
      <tr><td><code>--connectTimeoutMs</code></td><td><code>5000</code></td><td>TCP 连接超时（毫秒）</td></tr>
      <tr><td><code>--ioThreads</code></td><td><code>8</code></td><td>压测端 Netty 4.2 IO 线程数</td></tr>
      <tr><td><code>--clientPrefix</code></td><td><code>bench-client</code></td><td>客户端 ID 前缀</td></tr>
      <tr><td><code>--keepAliveSeconds</code></td><td><code>120</code></td><td>MQTT KeepAlive 秒数</td></tr>
      <tr><td><code>--cleanSession</code></td><td><code>true</code></td><td>是否使用 Clean Session</td></tr>
      <tr><td><code>--subscribe</code></td><td><code>false</code></td><td>连接后是否自动订阅 <code>topicPrefix/#</code></td></tr>
      <tr><td><code>--topicPrefix</code></td><td><code>bench/topic</code></td><td>压测主题前缀</td></tr>
      <tr><td><code>--topicShards</code></td><td><code>1024</code></td><td>发布主题分片数</td></tr>
      <tr><td><code>--publishRate</code></td><td><code>0</code></td><td>每秒发布消息数（<code>0</code> 表示仅测长连接）</td></tr>
      <tr><td><code>--payloadBytes</code></td><td><code>128</code></td><td>单条消息载荷字节数</td></tr>
      <tr><td><code>--qos</code></td><td><code>0</code></td><td>发布 QoS（支持 <code>0</code> / <code>1</code>）</td></tr>
      <tr><td><code>--reportSeconds</code></td><td><code>5</code></td><td>统计日志打印周期（秒）</td></tr>
    </tbody>
  </table>
</div>

<h3>常用压测场景命令</h3>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 场景 1：10k 纯长连接爬坡
mvn -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=10000 --connectRate=2000 --subscribe=false --publishRate=0"

# 场景 2：QoS 0 高吞吐发布与扇出
mvn -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=50000 --payloadBytes=128 --qos=0"

# 场景 3：QoS 1 持久化吞吐
mvn -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=20000 --payloadBytes=256 --qos=1"</code></pre>
</div>
`
  },
  {
    id: "config",
    group: "性能调优与配置参考",
    title: "完整配置项参考（全 9 个 YAML）",
    breadcrumb: "性能调优与配置参考 / Configuration Reference",
    lead: "覆盖优先级：JVM -D > jmqx.yaml（覆盖层） > config/*.yaml（模块默认） > 代码默认值。以下参数全部核对自项目源码默认 YAML。",
    source: "jmqx-app/src/main/resources/config/",
    html: `
<h2 id="cfg-broker">1. <code>config/broker.yaml</code>（网络、TLS 与限流）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>配置项</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.transport.type</code></td><td><code>auto</code></td><td><code>auto / io_uring / epoll / kqueue / nio</code></td></tr>
      <tr><td><code>jmqx.broker.host</code> / <code>port</code></td><td><code>0.0.0.0</code> / <code>1883</code></td><td>MQTT TCP 监听地址与端口</td></tr>
      <tr><td><code>jmqx.broker.bossThreads</code> / <code>workerThreads</code></td><td><code>1</code> / <code>0</code></td><td>Netty 线程数（<code>0</code> 表示默认 CPU×2）</td></tr>
      <tr><td><code>jmqx.broker.readerIdleSeconds</code></td><td><code>120</code></td><td>默认读空闲超时（MQTT 连接建立后按 KeepAlive×1.5 覆盖）</td></tr>
      <tr><td><code>jmqx.broker.maxQos</code></td><td><code>2</code></td><td>Broker 支持的最高 QoS（0/1/2）</td></tr>
      <tr><td><code>jmqx.broker.publish.noLocalEnabled</code></td><td><code>true</code></td><td>是否支持 No Local 防回投</td></tr>
      <tr><td><code>jmqx.broker.maxSubscriptionsPerClient</code></td><td><code>1000</code></td><td>单客户端最大订阅数量</td></tr>
      <tr><td><code>jmqx.broker.maxWillPayloadBytes</code></td><td><code>1048576</code></td><td>遗嘱最大字节数（1 MB）</td></tr>
      <tr><td><code>jmqx.broker.websocket.enabled</code> / <code>port</code> / <code>path</code></td><td><code>true</code> / <code>8083</code> / <code>/mqtt</code></td><td>WebSocket 接入配置</td></tr>
      <tr><td><code>jmqx.broker.mqtts.enabled</code> / <code>port</code></td><td><code>false</code> / <code>8883</code></td><td>MQTTS (TLS) 开关与端口</td></tr>
      <tr><td><code>jmqx.broker.wss.enabled</code> / <code>port</code> / <code>path</code></td><td><code>false</code> / <code>8084</code> / <code>/mqtt</code></td><td>WSS (TLS) 开关与端口</td></tr>
      <tr><td><code>jmqx.broker.tls.certChainFile</code> / <code>privateKeyFile</code></td><td>空</td><td>MQTTS/WSS 共用 PEM 证书链与私钥</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.clientId.enabled</code> / <code>perSecond</code></td><td><code>false</code> / <code>0</code></td><td>按 clientId 发布限流</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.ip.enabled</code> / <code>perSecond</code></td><td><code>false</code> / <code>0</code></td><td>按 IP 发布限流</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.publish.strategy</code></td><td><code>fixed_window</code></td><td><code>fixed_window / sliding_window / token_bucket</code></td></tr>
      <tr><td><code>jmqx.broker.rateLimit.connect.enabled</code> / <code>globalPerSecond</code> / <code>ipPerSecond</code></td><td><code>false</code> / <code>0</code> / <code>0</code></td><td>防重连风暴 CONNECT 限流</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.cleanupIntervalSeconds</code> / <code>idleSeconds</code></td><td><code>60</code> / <code>300</code></td><td>限流窗口清理周期与空闲阈值</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-storage">2. <code>config/retained.yaml</code> &amp; <code>shared.yaml</code>（统一存储与共享订阅）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>配置项</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.storage.rocksdb.path</code></td><td><code>data/jmqx-rocksdb</code></td><td>统一 9 列族 RocksDB 目录</td></tr>
      <tr><td><code>jmqx.storage.durability</code></td><td><code>balanced</code></td><td><code>strict / balanced / memory_first</code></td></tr>
      <tr><td><code>jmqx.storage.async.enabled</code> / <code>queueCapacity</code> / <code>workerCount</code></td><td><code>true</code> / <code>20000</code> / <code>2</code></td><td>异步存储写队列配置</td></tr>
      <tr><td><code>jmqx.retained.enabled</code></td><td><code>true</code></td><td>是否启用 Retained</td></tr>
      <tr><td><code>jmqx.retained.maxEntries</code> / <code>maxBytes</code> / <code>maxPayloadBytes</code></td><td><code>100000</code> / <code>256MB</code> / <code>1MB</code></td><td>Retained 内存与单条上限</td></tr>
      <tr><td><code>jmqx.retained.overflowStrategy</code></td><td><code>evict_lru</code></td><td><code>evict_lru / reject_new</code></td></tr>
      <tr><td><code>jmqx.will.persist.enabled</code></td><td><code>true</code></td><td>是否持久化遗嘱至 <code>cf_will</code></td></tr>
      <tr><td><code>jmqx.shared.maxSubscribersPerGroup</code></td><td><code>1000</code></td><td>单共享组最大订阅者数</td></tr>
      <tr><td><code>jmqx.shared.slowConsumerStrikeThreshold</code></td><td><code>3</code></td><td>慢消费者剔除阈值</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-cluster">3. <code>config/cluster.yaml</code>（Cluster 2.0 / Multi-Raft / 成员发现）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>配置项</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.node.id</code></td><td><code>node-1</code></td><td>集群内唯一节点 ID</td></tr>
      <tr><td><code>jmqx.cluster.role</code></td><td><code>core</code></td><td><code>core</code> 或 <code>replicant</code></td></tr>
      <tr><td><code>jmqx.cluster.coreEndpoints</code></td><td><code>127.0.0.1:7800</code></td><td>Core 地址列表（支持 <code>dns://service:port</code>）</td></tr>
      <tr><td><code>jmqx.cluster.core.bindHost</code> / <code>port</code></td><td><code>0.0.0.0</code> / <code>7800</code></td><td>Core 元数据 RPC 监听</td></tr>
      <tr><td><code>jmqx.cluster.netty.requestTimeoutMs</code> / <code>reconnectBackoffMs</code></td><td><code>3000</code> / <code>1000</code></td><td>RPC 超时与重连退避（ms）</td></tr>
      <tr><td><code>jmqx.cluster.netty.ackBatchSize</code> / <code>ackFlushIntervalMs</code></td><td><code>64</code> / <code>200</code></td><td>增量流 ACK 批大小与刷盘间隔</td></tr>
      <tr><td><code>jmqx.cluster.netty.replicantMaxInFlightEvents</code> / <code>PushBatchSize</code></td><td><code>2048</code> / <code>256</code></td><td>流控窗口与推送批次上限</td></tr>
      <tr><td><code>jmqx.cluster.nodeDownCleanupDelayMs</code></td><td><code>15000</code></td><td>节点断链后延迟清理路由窗口（ms）</td></tr>
      <tr><td><code>jmqx.cluster.replay.maxEvents</code></td><td><code>200000</code></td><td>Core 元数据重放缓冲上限</td></tr>
      <tr><td><code>jmqx.cluster.membership.enabled</code> / <code>heartbeatIntervalMs</code> / <code>leaseTtlMs</code></td><td><code>true</code> / <code>5000</code> / <code>15000</code></td><td>动态成员租约心跳</td></tr>
      <tr><td><code>jmqx.cluster.message.bindHost</code> / <code>port</code> / <code>stripesPerPeer</code></td><td><code>0.0.0.0</code> / <code>7900</code> / <code>2</code></td><td>条带化 TLV 转发（按 topic 哈希保序）</td></tr>
      <tr><td><code>jmqx.cluster.raft.groupId</code> / <code>routeShards</code> / <code>sessionShards</code></td><td><code>jmqx-metadata</code> / <code>4</code> / <code>4</code></td><td>Multi-Raft 分片设置</td></tr>
      <tr><td><code>jmqx.cluster.raft.serverId</code> / <code>initialConf</code></td><td><code>127.0.0.1:17800</code></td><td>Raft 地址与初始成员（不可为 <code>0.0.0.0</code>）</td></tr>
      <tr><td><code>jmqx.cluster.raft.electionTimeoutMs</code> / <code>snapshotIntervalSecs</code></td><td><code>1000</code> / <code>30</code></td><td>选主超时与快照间隔</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-sec-rules-admin">4. <code>security-*.yaml</code>、<code>bridge.yaml</code>、<code>rules.yaml</code> 与 <code>admin.yaml</code></h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>配置项</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.auth.chain</code> / <code>cacheMillis</code></td><td>空 / <code>60000</code></td><td>认证链顺序与 Caffeine 缓存 TTL（上限 200k）</td></tr>
      <tr><td><code>jmqx.acl.chain</code> / <code>defaultAllow</code> / <code>cacheMillis</code></td><td>空 / <code>false</code> / <code>60000</code></td><td>ACL 链、默认兜底与缓存 TTL（上限 500k）</td></tr>
      <tr><td><code>jmqx.bridge.enabled</code> / <code>types</code></td><td><code>false</code> / <code>kafka,rocketmq,mysql</code></td><td>传统消息桥接开关与目标</td></tr>
      <tr><td><code>jmqx.rules.enabled</code> / <code>jmqx.rules.file</code></td><td><code>true</code> / 空</td><td>SQL 规则引擎开关与外部声明式 YAML 路径</td></tr>
      <tr><td><code>jmqx.admin.panel.enabled</code> / <code>port</code> / <code>basePath</code></td><td><code>true</code> / <code>18081</code> / <code>/admin</code></td><td>管理控制台、API v2 与 <code>/metrics</code></td></tr>
      <tr><td><code>jmqx.admin.auth.username</code> / <code>password</code> / <code>role</code></td><td><code>admin</code> / <code>public</code> / <code>super_admin</code></td><td>默认管理员账号（生产环境务必更改）</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
