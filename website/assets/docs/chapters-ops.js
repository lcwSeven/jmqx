export const OPS_CHAPTERS = [
  {
    id: "deployment",
    group: "部署、集群与运维",
    title: "多节点集群部署与 TLS 配置",
    breadcrumb: "部署、集群与运维 / Cluster Deployment",
    lead: "生产环境推荐采用 3 Core + N Replicant 拓扑。本节给出完整的端口规划、逐节点启动参数模板、Multi-Raft 分片配置以及 MQTTS/WSS 证书启用方式。",
    source: "jmqx-app/src/main/resources/config/cluster.yaml",
    html: `
<h2 id="dep-ports">完整端口矩阵（8 端口）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>端口</th><th>配置键</th><th>用途</th><th>安全域</th></tr></thead>
    <tbody>
      <tr><td><code>1883</code></td><td><code>jmqx.broker.port</code></td><td>MQTT over TCP</td><td>公网 / LB</td></tr>
      <tr><td><code>8883</code></td><td><code>jmqx.broker.mqtts.port</code></td><td>MQTTS (TLS)</td><td>公网 / LB</td></tr>
      <tr><td><code>8083</code></td><td><code>jmqx.broker.websocket.port</code></td><td>MQTT over WS（路径 <code>/mqtt</code>）</td><td>公网 / LB</td></tr>
      <tr><td><code>8084</code></td><td><code>jmqx.broker.wss.port</code></td><td>MQTT over WSS (TLS)</td><td>公网 / LB</td></tr>
      <tr><td><code>7800</code></td><td><code>jmqx.cluster.core.port</code></td><td>多路复用元数据 RPC</td><td>仅集群内网</td></tr>
      <tr><td><code>7900</code></td><td><code>jmqx.cluster.message.port</code></td><td>条带化 Direct <code>ByteBuf</code> TLV 转发</td><td>仅集群内网</td></tr>
      <tr><td><code>17800</code></td><td><code>jmqx.cluster.raft.serverId</code></td><td>SOFAJRaft Multi-Raft 共识</td><td>仅 Core 内网</td></tr>
      <tr><td><code>18081</code></td><td><code>jmqx.admin.panel.port</code></td><td>控制台、API v2、探针、<code>/metrics</code></td><td>内网 / 监控</td></tr>
    </tbody>
  </table>
</div>

<h2 id="dep-cluster">3 Core + N Replicant 裸机/虚机启动示例</h2>
<p>假设三台 Core IP 为 <code>10.0.0.11 / 10.0.0.12 / 10.0.0.13</code>，一台 Replicant IP 为 <code>10.0.0.21</code>：</p>
<div class="code-block">
  <div class="code-head"><span>Core 节点 1（core-1 @ 10.0.0.11）</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>java -Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -Djmqx.node.id=core-1 \\
  -Djmqx.cluster.role=core \\
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \\
  -Djmqx.cluster.raft.routeShards=4 \\
  -Djmqx.cluster.raft.sessionShards=4 \\
  -Djmqx.cluster.raft.serverId=10.0.0.11:17800 \\
  -Djmqx.cluster.raft.initialConf=10.0.0.11:17800,10.0.0.12:17800,10.0.0.13:17800 \\
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.11:7900 \\
  -Djmqx.storage.durability=balanced \\
  -jar jmqx-app/target/jmqx-app.jar</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>Replicant 节点（replicant-1 @ 10.0.0.21）</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>java -Xms4g -Xmx4g -XX:+UseZGC -XX:+UseCompactObjectHeaders \\
  --add-opens=java.base/java.util=ALL-UNNAMED \\
  --add-opens=java.base/java.lang=ALL-UNNAMED \\
  -Djmqx.node.id=replicant-1 \\
  -Djmqx.cluster.role=replicant \\
  -Djmqx.cluster.coreEndpoints=10.0.0.11:7800,10.0.0.12:7800,10.0.0.13:7800 \\
  -Djmqx.cluster.message.advertiseEndpoint=10.0.0.21:7900 \\
  -Djmqx.storage.durability=memory_first \\
  -jar jmqx-app/target/jmqx-app.jar</code></pre>
</div>
<div class="callout warning">
  <strong class="callout-title">关键注意点</strong>
  <p><code>jmqx.cluster.raft.serverId</code> 必须填写其他 Core 节点可路由到的真实 IP 或 FQDN，<strong>绝对不能</strong>使用 <code>0.0.0.0</code>。<code>routeShards</code> 与 <code>sessionShards</code> 同时设为 <code>0</code> 时会退化为旧版单 Raft 组。</p>
</div>

<h2 id="dep-tls">启用 MQTTS (8883) 与 WSS (8884) TLS</h2>
<p>MQTTS 与 WSS 共用同一组 PEM 证书配置：</p>
<div class="code-block">
  <div class="code-head"><span>config/broker.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  broker:
    mqtts:
      enabled: true
      port: 8883
    wss:
      enabled: true
      port: 8884
      path: /mqtt
    tls:
      certChainFile: /etc/jmqx/certs/fullchain.pem
      privateKeyFile: /etc/jmqx/certs/privkey.pem
      privateKeyPassword: ""</code></pre>
</div>
`
  },
  {
    id: "kubernetes",
    group: "部署、集群与运维",
    title: "Kubernetes 生产部署与零中断升级",
    breadcrumb: "部署、集群与运维 / Kubernetes",
    lead: "仓库 deploy/k8s/ 目录提供了开箱即用的 Core StatefulSet、Replicant Deployment + HPA 与无头服务发现清单，内置 /healthz、/readyz 与 preStop 优雅排水闭环。",
    source: "deploy/k8s/jmqx-core-statefulset.yaml",
    html: `
<h2 id="k8s-apply">一键部署清单</h2>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 1. 部署 3 副本 Core StatefulSet + Headless Service + 50Gi PVC
kubectl apply -f deploy/k8s/jmqx-core-statefulset.yaml

# 2. 部署可弹性扩容的 Replicant Deployment + HPA (2~20 副本, CPU 70%) + LB Service
kubectl apply -f deploy/k8s/jmqx-replicant-deployment.yaml

# 3. 部署 Prometheus ServiceMonitor
kubectl apply -f deploy/monitoring/prometheus-servicemonitor.yaml

# 4. 检查滚动状态与集群成员
kubectl get pods -l app.kubernetes.io/name=jmqx
kubectl exec -it jmqx-core-0 -- curl -s http://127.0.0.1:18081/readyz</code></pre>
</div>

<h2 id="k8s-dns"><code>dns://</code> 动态种子发现</h2>
<p>Replicant 与 Core 均通过 <code>-Djmqx.cluster.coreEndpoints=dns://jmqx-core-headless:7800</code> 解析 Headless Service A 记录自动发现全部 Core 节点；同时 <code>ClusterMembershipHeartbeatService</code> 每 5 秒续约租约（TTL 15 秒）并动态更新消息转发端点表，无需人工维护静态 <code>nodeEndpoints</code>。</p>

<h2 id="k8s-drain">零中断滚动发布与优雅排水时序</h2>
<ol>
  <li><strong>触发排水</strong>：Pod 收到终止信号前，Kubernetes 执行 <code>lifecycle.preStop</code> 调用 <code>POST http://127.0.0.1:18081/api/v2/node/drain</code>（默认 <code>500 conn/s</code>）。</li>
  <li><strong>摘除流量</strong>：排水标记置位后，<code>GET /readyz</code> 立即返回 <code>HTTP 503 {"status":"DRAINING","remainingSessions":...}</code>，新 <code>CONNECT</code> 返回 Server Unavailable。</li>
  <li><strong>平滑迁移</strong>：<code>GracefulDrainController</code> 在虚拟线程中按速率限速向存量 MQTT 5.0 连接下发 <code>DISCONNECT(0x8B)</code>，避免瞬时重连风暴。</li>
  <li><strong>集群通知</strong>：心跳同步 <code>draining=true</code> 给全集群；待连接归零或 <code>terminationGracePeriodSeconds: 90</code> 结束前安全退出。</li>
</ol>
<div class="code-block">
  <div class="code-head"><span>手动触发与进度查询</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>curl -u admin:public -X POST http://127.0.0.1:18081/api/v2/node/drain \\
  -H 'Content-Type: application/json' -d '{"ratePerSecond":500}'

curl -u admin:public http://127.0.0.1:18081/api/v2/node/drain
# {"draining":true,"initialSessions":12000,"remainingSessions":4300,"ratePerSecond":500,...}</code></pre>
</div>
`
  },
  {
    id: "observability",
    group: "部署、集群与运维",
    title: "监控告警、REST API v2 与控制台",
    breadcrumb: "部署、集群与运维 / Observability & API v2",
    lead: "内置 Micrometer + Prometheus 指标注册表、Grafana 监控大盘、可直接落地的 Alertmanager 告警规则、模块化 REST API v2 以及 Vue 3 管理控制台。",
    source: "jmqx-app/src/main/java/com/jmqx/observability/BrokerMetricsRegistry.java",
    html: `
<h2 id="obs-metrics">Prometheus 核心指标清单（<code>/metrics</code>）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>指标名</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx_connections_active</code></td><td>当前活跃 TCP / WS 连接数</td></tr>
      <tr><td><code>jmqx_sessions_active</code></td><td>当前在线会话数</td></tr>
      <tr><td><code>jmqx_bytes_inbound</code> / <code>jmqx_bytes_outbound</code></td><td>累计入站 / 出站字节数（建议用 <code>rate(...[1m])</code>）</td></tr>
      <tr><td><code>jmqx_retained_entries</code> / <code>bytes</code> / <code>evicted</code></td><td>Retained 条数、占用字节与驱逐总数</td></tr>
      <tr><td><code>jmqx_security_auth_success</code> / <code>failure</code> / <code>error</code></td><td>连接认证成功、拒绝与异常数</td></tr>
      <tr><td><code>jmqx_security_acl_allow</code> / <code>deny</code></td><td>发布 ACL 放行与拒绝数</td></tr>
      <tr><td><code>jmqx_cluster_members_active</code></td><td>当前租约有效的集群成员数</td></tr>
      <tr><td><code>jmqx_rules_count</code></td><td>活跃 SQL 规则数量</td></tr>
      <tr><td><code>jmqx_node_draining</code></td><td><code>1</code> 表示排水中，<code>0</code> 表示正常服务</td></tr>
      <tr><td><code>jvm_memory_used_bytes</code> / <code>jvm_gc_pause_seconds_max</code></td><td>JVM 堆内存与 ZGC 最大停顿秒数</td></tr>
    </tbody>
  </table>
</div>

<h2 id="obs-alerts">推荐 Prometheus 告警规则（PromQL）</h2>
<div class="code-block">
  <div class="code-head"><span>jmqx-alerts.yml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>groups:
  - name: jmqx-broker
    rules:
      - alert: JmqxHighGcPause
        expr: jvm_gc_pause_seconds_max &gt; 0.05
        for: 2m
        labels: { severity: warning }
        annotations:
          summary: "JMQX ZGC 最大停顿超过 50ms (node={{ $labels.node }})"

      - alert: JmqxAuthErrorSpike
        expr: rate(jmqx_security_auth_error[2m]) &gt; 5
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "JMQX 外部认证源异常率飙升 (node={{ $labels.node }})"

      - alert: JmqxClusterMemberDown
        expr: min(jmqx_cluster_members_active) &lt; 3
        for: 1m
        labels: { severity: critical }
        annotations:
          summary: "JMQX 活跃集群成员低于 3 个"

      - alert: JmqxRetainedEvicting
        expr: rate(jmqx_retained_evicted[5m]) &gt; 10
        for: 5m
        labels: { severity: warning }
        annotations:
          summary: "JMQX Retained 存储持续触发 LRU 驱逐"</code></pre>
</div>

<h2 id="obs-api">REST API v2 全量接口（Basic Auth）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>方法</th><th>路径</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/status</code></td><td>节点 ID、角色、JDK 版本、连接/会话、堆内存、排水状态、规则数</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/cluster/members</code></td><td>活跃集群成员租约列表</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/rules</code></td><td>全部规则与匹配/Sink 指标（<code>evaluated/matched/failed/delivered/dropped/deadLetter</code>）</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/rules</code></td><td>校验 SQL、创建/更新规则并通过 Multi-Raft 复制与持久化</td></tr>
      <tr><td><span class="method-badge delete">DELETE</span></td><td><code>/api/v2/rules/{id}</code></td><td>删除规则并释放其 Sink 资源（全集群同步）</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/node/drain</code></td><td>查询排水进度与剩余会话数</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/node/drain</code></td><td>按指定速率启动优雅排水</td></tr>
    </tbody>
  </table>
</div>
<div class="code-block">
  <div class="code-head"><span>GET /api/v2/status 响应示例</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>{
  "nodeId": "core-0",
  "nodeRole": "CORE",
  "nodeIp": "10.244.0.12",
  "javaVersion": "25.0.1",
  "activeConnections": 12450,
  "activeSessions": 12450,
  "draining": false,
  "heapUsedBytes": 512000000,
  "heapMaxBytes": 2147483648,
  "ruleCount": 3
}</code></pre>
</div>

<h2 id="obs-console">内嵌 Vue 3 管理控制台（<code>/admin/</code>）</h2>
<p>访问 <code>http://&lt;node&gt;:18081/admin/</code>，除传统集群概览、客户端、黑名单、Auth/ACL、内置用户与桥接管理外，v2.2 新增两个专用页面：</p>
<ul>
  <li><strong>SQL 规则引擎</strong>：可视化管理全部规则、实时查看 <code>eval / match / fail</code> 与各 Sink <code>delivered / dropped / dlq</code> 指标，提供 <code>republish / webhook / kafka / jdbc / log</code> 动态表单。</li>
  <li><strong>节点运维</strong>：实时显示节点 v2 状态卡片、Multi-Raft 活跃成员租约表，以及带二次确认弹窗的优雅排水控制台。</li>
</ul>
`
  },
  {
    id: "failure-drill",
    group: "部署、集群与运维",
    title: "集群故障演练与排障手册",
    breadcrumb: "部署、集群与运维 / Failure Drill & FAQ",
    lead: "提供 4 套可直接执行的生产级故障演练 SOP，以及开发运维高频问题排查清单。",
    source: "docs/05-cluster-failure-drill.md",
    html: `
<h2 id="drill-sops">4 套标准故障演练 SOP</h2>
<h3>演练 1：Core Leader 进程强制终止（验证 Multi-Raft 自动选主）</h3>
<ol>
  <li>准备 3 Core + 2 Replicant，记录当前各节点 <code>GET /api/v2/cluster/members</code>。</li>
  <li>强制停止一个 Core 节点，观察日志中其余 2 节点在 <code>electionTimeoutMs</code>（默认 <code>1000ms</code>）内完成新 Leader 选举。</li>
  <li>在 Replicant 上持续发起订阅与 <code>POST /api/v2/rules</code>，确认写入仍可成功提交。</li>
</ol>
<h3>演练 2：单 Core 离线重启追平</h3>
<p>重新拉起被停止的 Core 节点，确认 Raft 自动通过日志/快照追平，且原有 <code>cf_admin</code> 规则、<code>cf_retained</code> 与 <code>cf_session</code> 均保持一致。</p>
<h3>演练 3：Replicant 短时断链与重放缓冲</h3>
<p>隔离某台 Replicant 与 Core 的 <code>7800</code> 端口 5 秒（小于默认 <code>nodeDownCleanupDelayMs=15000</code>），恢复网络后观察 <code>NettyMetadataReplicantSyncClient</code> 自动重连并从断点序号无损追平，全局路由无需重建。</p>
<h3>演练 4：优雅排水无损迁移</h3>
<p>压测保持 5k MQTT 5.0 连接在线，调用 <code>POST /api/v2/node/drain</code>，验证 <code>/readyz</code> 切换为 <code>503</code>，客户端平稳迁往其他健康节点且无大量连接错误。</p>

<h2 id="drill-faq">高频排障 FAQ</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>现象</th><th>原因与处理方案</th></tr></thead>
    <tbody>
      <tr><td>启动报 <code>Unable to make field ... ArrayList.elementData accessible</code></td><td>JVM 缺少反射开放参数，补齐 <code>--add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED</code>。</td></tr>
      <tr><td>RocksDB 抛 <code>LOCK: No locks available</code></td><td>同一 <code>jmqx.storage.rocksdb.path</code> 被多个进程同时打开。每个节点必须配置独立数据目录或独立 PVC。</td></tr>
      <tr><td>共享订阅消费者收不到消息</td><td>依次检查：① 格式是否为 <code>$share/{group}/{filter}</code>；② topic 是否匹配；③ ACL 是否放行 <code>SUBSCRIBE</code> 与 <code>PUBLISH</code>；④ 消费者连接是否 <code>writable</code>；⑤ Multi-Raft 分片是否已选主。</td></tr>
      <tr><td>如何确认 Linux 已启用 <code>io_uring</code> / <code>epoll</code></td><td>查看启动日志中的 <code>NettyTransportSupport</code> 探测输出；或显式传入 <code>-Djmqx.transport.type=io_uring</code> / <code>epoll</code>。</td></tr>
      <tr><td>规则更新返回 HTTP <code>400</code></td><td><code>RuleSqlParser</code> 拦截了语法错误（如缺少 <code>FROM "topicFilter"</code> 或主题未加引号），按响应体 <code>message</code> 修正即可，不会污染运行中规则。</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
