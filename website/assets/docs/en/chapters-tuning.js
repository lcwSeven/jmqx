export const TUNING_CHAPTERS = [
  {
    id: "best-practices",
    group: "Performance Tuning & Config Reference",
    title: "Performance Tuning, Capacity Planning & Benchmark Guide",
    breadcrumb: "Performance Tuning & Config Reference / Tuning & Benchmark",
    lead: "Covers JVM and Linux kernel tuning, topic and security pipeline best practices, capacity sizing references, and all 16 CLI flags of the built-in Netty 4.2 benchmark tool jmqx-bench.",
    source: "jmqx-bench/src/main/java/com/jmqx/bench/JmqxBenchApplication.java",
    html: `
<h2 id="bp-sizing">Single-Node Capacity Reference (JDK 25 + ZGC + Compact Headers)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Target Scale (Connections)</th><th>Recommended Role &amp; Durability</th><th>CPU / Memory</th><th>Key JVM / OS Settings</th></tr></thead>
    <tbody>
      <tr><td>100k connections</td><td>Core or Replicant (<code>balanced</code>)</td><td>4C / 8GB</td><td><code>-Xms4g -Xmx4g -XX:+UseZGC</code></td></tr>
      <tr><td>300k connections</td><td>Replicant (<code>memory_first</code>)</td><td>8C / 16GB</td><td><code>-Xms8g -Xmx8g -XX:+UseZGC -XX:+UseCompactObjectHeaders</code></td></tr>
      <tr><td>1M+ connections</td><td>3 Core + N Replicant cluster</td><td>8-16C / 16-32GB per node</td><td>Enable <code>io_uring</code> / <code>epoll</code> + <code>nofile=2097152</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="bp-linux">Linux Kernel Parameters &amp; File Descriptors</h2>
<div class="code-block">
  <div class="code-head"><span>/etc/sysctl.d/99-jmqx.conf</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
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
  <div class="code-head"><span>/etc/security/limits.d/jmqx.conf</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>* soft nofile 2097152
* hard nofile 2097152</code></pre>
</div>

<h2 id="bp-guidelines">Production Best Practices Checklist</h2>
<ul>
  <li><strong>Topic Design</strong>: Prefer exact topics (Tier 1 O(1) hash lookup with zero Set allocation), and avoid root-level <code>#</code> subscriptions or deeply nested wildcards; enable MQTT 5.0 <code>Topic Alias</code> for high-frequency telemetry.</li>
  <li><strong>Auth / ACL Avalanche Protection</strong>: Order chains from "high hit-rate / low latency" to "low hit-rate external sources"; tune Caffeine TTL and capacity carefully, and always configure timeouts and rate limits for external HTTP providers.</li>
  <li><strong>Rule Engine Isolation</strong>: Do not co-locate slow external sinks (Webhook/JDBC) with critical Republish sinks inside the same rule; monitor <code>dropped</code> / <code>deadLetter</code> and scale downstream consumers promptly.</li>
  <li><strong>Retained Governance</strong>: Always cap <code>maxEntries</code>, <code>maxBytes</code>, and <code>maxPayloadBytes</code> in production, keeping the default <code>evict_lru</code> overflow strategy.</li>
  <li><strong>Multi-Raft Tuning</strong>: Default <code>routeShards=4</code> / <code>sessionShards=4</code> can be raised to <code>8</code> based on Core CPU cores for write-heavy clusters; mount dedicated low-latency SSDs on Core nodes.</li>
</ul>

<h2 id="bp-bench"><code>jmqx-bench</code> Complete CLI Reference</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Flag</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>--host</code></td><td><code>127.0.0.1</code></td><td>Target broker hostname or IP</td></tr>
      <tr><td><code>--port</code></td><td><code>1883</code></td><td>Target broker port</td></tr>
      <tr><td><code>--clients</code></td><td><code>10000</code></td><td>Total concurrent clients</td></tr>
      <tr><td><code>--connectRate</code></td><td><code>2000</code></td><td>Maximum CONNECT attempts per second</td></tr>
      <tr><td><code>--connectTimeoutMs</code></td><td><code>5000</code></td><td>TCP connect timeout (milliseconds)</td></tr>
      <tr><td><code>--ioThreads</code></td><td><code>8</code></td><td>Netty 4.2 I/O threads on the benchmark client</td></tr>
      <tr><td><code>--clientPrefix</code></td><td><code>bench-client</code></td><td>Client ID prefix</td></tr>
      <tr><td><code>--keepAliveSeconds</code></td><td><code>120</code></td><td>MQTT KeepAlive interval in seconds</td></tr>
      <tr><td><code>--cleanSession</code></td><td><code>true</code></td><td>Whether to use Clean Session</td></tr>
      <tr><td><code>--subscribe</code></td><td><code>false</code></td><td>Automatically subscribe to <code>topicPrefix/#</code> after connecting</td></tr>
      <tr><td><code>--topicPrefix</code></td><td><code>bench/topic</code></td><td>Benchmark topic prefix</td></tr>
      <tr><td><code>--topicShards</code></td><td><code>1024</code></td><td>Number of publish topic shards</td></tr>
      <tr><td><code>--publishRate</code></td><td><code>0</code></td><td>Messages published per second (<code>0</code> for connection-only test)</td></tr>
      <tr><td><code>--payloadBytes</code></td><td><code>128</code></td><td>Payload size per message in bytes</td></tr>
      <tr><td><code>--qos</code></td><td><code>0</code></td><td>Publish QoS level (supports <code>0</code> / <code>1</code>)</td></tr>
      <tr><td><code>--reportSeconds</code></td><td><code>5</code></td><td>Statistics reporting interval (seconds)</td></tr>
    </tbody>
  </table>
</div>

<h3>Common Benchmark Scenarios</h3>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Scenario 1: 10k idle connection ramp-up
mvn -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=10000 --connectRate=2000 --subscribe=false --publishRate=0"

# Scenario 2: QoS 0 high-throughput publish &amp; fan-out
mvn -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=50000 --payloadBytes=128 --qos=0"

# Scenario 3: QoS 1 persistent throughput
mvn -pl jmqx-bench -am exec:java \\
  -Dexec.args="--host=127.0.0.1 --port=1883 --clients=2000 --subscribe=true --publishRate=20000 --payloadBytes=256 --qos=1"</code></pre>
</div>
`
  },
  {
    id: "config",
    group: "Performance Tuning & Config Reference",
    title: "Complete Configuration Reference (All 9 YAML Files)",
    breadcrumb: "Performance Tuning & Config Reference / Configuration Reference",
    lead: "Precedence order: JVM -D > jmqx.yaml (override layer) > config/*.yaml (module defaults) > code defaults. Every key below is verified against the repository's default YAML files.",
    source: "jmqx-app/src/main/resources/config/",
    html: `
<h2 id="cfg-broker">1. <code>config/broker.yaml</code> (Network, TLS &amp; Rate Limiting)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.transport.type</code></td><td><code>auto</code></td><td><code>auto / io_uring / epoll / kqueue / nio</code></td></tr>
      <tr><td><code>jmqx.broker.host</code> / <code>port</code></td><td><code>0.0.0.0</code> / <code>1883</code></td><td>MQTT TCP bind address and port</td></tr>
      <tr><td><code>jmqx.broker.bossThreads</code> / <code>workerThreads</code></td><td><code>1</code> / <code>0</code></td><td>Netty thread counts (<code>0</code> defaults to CPU×2)</td></tr>
      <tr><td><code>jmqx.broker.readerIdleSeconds</code></td><td><code>120</code></td><td>Default read idle timeout (overridden by KeepAlive×1.5 once connected)</td></tr>
      <tr><td><code>jmqx.broker.maxQos</code></td><td><code>2</code></td><td>Maximum QoS supported by the broker (0/1/2)</td></tr>
      <tr><td><code>jmqx.broker.publish.noLocalEnabled</code></td><td><code>true</code></td><td>Enable MQTT 5.0 No Local loopback prevention</td></tr>
      <tr><td><code>jmqx.broker.maxSubscriptionsPerClient</code></td><td><code>1000</code></td><td>Maximum subscriptions per client</td></tr>
      <tr><td><code>jmqx.broker.maxWillPayloadBytes</code></td><td><code>1048576</code></td><td>Maximum Will payload size (1 MB)</td></tr>
      <tr><td><code>jmqx.broker.websocket.enabled</code> / <code>port</code> / <code>path</code></td><td><code>true</code> / <code>8083</code> / <code>/mqtt</code></td><td>WebSocket listener configuration</td></tr>
      <tr><td><code>jmqx.broker.mqtts.enabled</code> / <code>port</code></td><td><code>false</code> / <code>8883</code></td><td>MQTTS (TLS) toggle and port</td></tr>
      <tr><td><code>jmqx.broker.wss.enabled</code> / <code>port</code> / <code>path</code></td><td><code>false</code> / <code>8084</code> / <code>/mqtt</code></td><td>WSS (TLS) toggle and port</td></tr>
      <tr><td><code>jmqx.broker.tls.certChainFile</code> / <code>privateKeyFile</code></td><td>empty</td><td>Shared PEM certificate chain and private key for MQTTS/WSS</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.clientId.enabled</code> / <code>perSecond</code></td><td><code>false</code> / <code>0</code></td><td>Per-clientId publish rate limit</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.ip.enabled</code> / <code>perSecond</code></td><td><code>false</code> / <code>0</code></td><td>Per-IP publish rate limit</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.publish.strategy</code></td><td><code>fixed_window</code></td><td><code>fixed_window / sliding_window / token_bucket</code></td></tr>
      <tr><td><code>jmqx.broker.rateLimit.connect.enabled</code> / <code>globalPerSecond</code> / <code>ipPerSecond</code></td><td><code>false</code> / <code>0</code> / <code>0</code></td><td>CONNECT rate limiting against reconnect storms</td></tr>
      <tr><td><code>jmqx.broker.rateLimit.cleanupIntervalSeconds</code> / <code>idleSeconds</code></td><td><code>60</code> / <code>300</code></td><td>Rate-limit window cleanup interval and idle threshold</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-storage">2. <code>config/retained.yaml</code> &amp; <code>shared.yaml</code> (Unified Storage &amp; Shared Subscriptions)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.storage.rocksdb.path</code></td><td><code>data/jmqx-rocksdb</code></td><td>Unified 9-column-family RocksDB directory</td></tr>
      <tr><td><code>jmqx.storage.durability</code></td><td><code>balanced</code></td><td><code>strict / balanced / memory_first</code></td></tr>
      <tr><td><code>jmqx.storage.async.enabled</code> / <code>queueCapacity</code> / <code>workerCount</code></td><td><code>true</code> / <code>20000</code> / <code>2</code></td><td>Async storage write queue configuration</td></tr>
      <tr><td><code>jmqx.retained.enabled</code></td><td><code>true</code></td><td>Enable Retained messages</td></tr>
      <tr><td><code>jmqx.retained.maxEntries</code> / <code>maxBytes</code> / <code>maxPayloadBytes</code></td><td><code>100000</code> / <code>256MB</code> / <code>1MB</code></td><td>Retained memory and per-entry limits</td></tr>
      <tr><td><code>jmqx.retained.overflowStrategy</code></td><td><code>evict_lru</code></td><td><code>evict_lru / reject_new</code></td></tr>
      <tr><td><code>jmqx.will.persist.enabled</code></td><td><code>true</code></td><td>Persist Will messages to <code>cf_will</code></td></tr>
      <tr><td><code>jmqx.shared.maxSubscribersPerGroup</code></td><td><code>1000</code></td><td>Maximum subscribers per shared group</td></tr>
      <tr><td><code>jmqx.shared.slowConsumerStrikeThreshold</code></td><td><code>3</code></td><td>Slow consumer eviction strike threshold</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-cluster">3. <code>config/cluster.yaml</code> (Cluster 2.0 / Multi-Raft / Discovery)</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.node.id</code></td><td><code>node-1</code></td><td>Unique node ID within the cluster</td></tr>
      <tr><td><code>jmqx.cluster.role</code></td><td><code>core</code></td><td><code>core</code> or <code>replicant</code></td></tr>
      <tr><td><code>jmqx.cluster.coreEndpoints</code></td><td><code>127.0.0.1:7800</code></td><td>Core seed list (supports <code>dns://service:port</code>)</td></tr>
      <tr><td><code>jmqx.cluster.core.bindHost</code> / <code>port</code></td><td><code>0.0.0.0</code> / <code>7800</code></td><td>Core metadata RPC listener</td></tr>
      <tr><td><code>jmqx.cluster.netty.requestTimeoutMs</code> / <code>reconnectBackoffMs</code></td><td><code>3000</code> / <code>1000</code></td><td>RPC timeout and reconnect backoff (ms)</td></tr>
      <tr><td><code>jmqx.cluster.netty.ackBatchSize</code> / <code>ackFlushIntervalMs</code></td><td><code>64</code> / <code>200</code></td><td>Delta stream ACK batch size and flush interval</td></tr>
      <tr><td><code>jmqx.cluster.netty.replicantMaxInFlightEvents</code> / <code>PushBatchSize</code></td><td><code>2048</code> / <code>256</code></td><td>Flow-control window and push batch limit</td></tr>
      <tr><td><code>jmqx.cluster.nodeDownCleanupDelayMs</code></td><td><code>15000</code></td><td>Grace window before cleaning routes after node disconnect (ms)</td></tr>
      <tr><td><code>jmqx.cluster.replay.maxEvents</code></td><td><code>200000</code></td><td>Core metadata replay buffer cap</td></tr>
      <tr><td><code>jmqx.cluster.membership.enabled</code> / <code>heartbeatIntervalMs</code> / <code>leaseTtlMs</code></td><td><code>true</code> / <code>5000</code> / <code>15000</code></td><td>Dynamic member lease heartbeat settings</td></tr>
      <tr><td><code>jmqx.cluster.message.bindHost</code> / <code>port</code> / <code>stripesPerPeer</code></td><td><code>0.0.0.0</code> / <code>7900</code> / <code>2</code></td><td>Striped TLV forwarding (ordered by topic hash)</td></tr>
      <tr><td><code>jmqx.cluster.raft.groupId</code> / <code>routeShards</code> / <code>sessionShards</code></td><td><code>jmqx-metadata</code> / <code>4</code> / <code>4</code></td><td>Multi-Raft shard settings</td></tr>
      <tr><td><code>jmqx.cluster.raft.serverId</code> / <code>initialConf</code></td><td><code>127.0.0.1:17800</code></td><td>Raft address and initial members (must not be <code>0.0.0.0</code>)</td></tr>
      <tr><td><code>jmqx.cluster.raft.electionTimeoutMs</code> / <code>snapshotIntervalSecs</code></td><td><code>1000</code> / <code>30</code></td><td>Election timeout and snapshot interval</td></tr>
    </tbody>
  </table>
</div>

<h2 id="cfg-sec-rules-admin">4. <code>security-*.yaml</code>, <code>bridge.yaml</code>, <code>rules.yaml</code> &amp; <code>admin.yaml</code></h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Config Key</th><th>Default</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.auth.chain</code> / <code>cacheMillis</code></td><td>empty / <code>60000</code></td><td>Auth chain order and Caffeine cache TTL (cap 200k)</td></tr>
      <tr><td><code>jmqx.acl.chain</code> / <code>defaultAllow</code> / <code>cacheMillis</code></td><td>empty / <code>false</code> / <code>60000</code></td><td>ACL chain, default fallback, and cache TTL (cap 500k)</td></tr>
      <tr><td><code>jmqx.bridge.enabled</code> / <code>types</code></td><td><code>false</code> / <code>kafka,rocketmq,mysql</code></td><td>Legacy message bridge toggle and targets</td></tr>
      <tr><td><code>jmqx.rules.enabled</code> / <code>jmqx.rules.file</code></td><td><code>true</code> / empty</td><td>SQL rule engine toggle and external declarative YAML path</td></tr>
      <tr><td><code>jmqx.admin.panel.enabled</code> / <code>port</code> / <code>basePath</code></td><td><code>true</code> / <code>18081</code> / <code>/admin</code></td><td>Admin console, API v2, and <code>/metrics</code></td></tr>
      <tr><td><code>jmqx.admin.auth.username</code> / <code>password</code> / <code>role</code></td><td><code>admin</code> / <code>public</code> / <code>super_admin</code></td><td>Default admin account (change in production)</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
