export const OPS_CHAPTERS = [
  {
    id: "deployment",
    group: "部署、集群与运维",
    title: "多节点集群部署与 TLS 配置",
    breadcrumb: "部署、集群与运维 / Cluster Deployment",
    lead: "先通过集群架构图理解 Core 与 Replicant 各自的角色和跨节点消息流转原理，再按 3 Core + N Replicant 拓扑完成端口规划、节点启动与 TLS 配置。",
    source: "jmqx-app/src/main/resources/config/cluster.yaml",
    html: `
<h2 id="dep-architecture">集群架构与原理（Core + Replicant）</h2>
<p>JMQX 集群采用<strong>控制与接入分离</strong>的设计：把“管状态的集群大脑（Core）”和“接设备的干活节点（Replicant）”拆开，各自独立扩缩容，既保证高可用又避免中心节点成为流量瓶颈。</p>

<figure class="doc-diagram">
  <div class="doc-diagram-scroll">
    <svg viewBox="0 0 880 540" role="img" aria-labelledby="jmqx-ops-zh-arch-title">
      <title id="jmqx-ops-zh-arch-title">JMQX Core 与 Replicant 集群架构图</title>
      <defs>
        <marker id="ops-zh-arrow-sky" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#7dd3fc"/>
        </marker>
        <marker id="ops-zh-arrow-cyan" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#38bdf8"/>
        </marker>
        <marker id="ops-zh-arrow-emerald" viewBox="0 0 10 10" refX="8" refY="5" markerWidth="6" markerHeight="6" orient="auto-start-reverse">
          <path d="M 0 1.5 L 9 5 L 0 8.5 z" fill="#34d399"/>
        </marker>
      </defs>

      <!-- Layer 1: Devices & Clients -->
      <g>
        <rect x="60" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="147.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">网联汽车</text>
        <text x="147.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>

        <rect x="255" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="342.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">工厂设备与传感器</text>
        <text x="342.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>

        <rect x="450" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="537.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">智能家居 &amp; 能源</text>
        <text x="537.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">MQTT / MQTTS</text>

        <rect x="645" y="18" width="175" height="48" rx="10" fill="#111c31" stroke="rgba(125,211,252,0.45)"/>
        <text x="732.5" y="40" text-anchor="middle" fill="#f8fafc" font-size="13" font-weight="700">手机 App &amp; Web</text>
        <text x="732.5" y="56" text-anchor="middle" fill="#94a3b8" font-size="10.5">WS / WSS (/mqtt)</text>
      </g>

      <!-- Devices -> Load Balancer -->
      <g stroke="#7dd3fc" stroke-width="1.8" fill="none" marker-end="url(#ops-zh-arrow-sky)">
        <path d="M147.5 66 L245 108"/>
        <path d="M342.5 66 L375 108"/>
        <path d="M537.5 66 L505 108"/>
        <path d="M732.5 66 L635 108"/>
      </g>

      <!-- Layer 2: L4 Load Balancer -->
      <rect x="130" y="110" width="620" height="48" rx="12" fill="#13223b" stroke="#7dd3fc" stroke-width="1.6"/>
      <text x="440" y="131" text-anchor="middle" fill="#f8fafc" font-size="13.5" font-weight="700">四层负载均衡器（HAProxy / Nginx / 云 NLB / K8s Service）</text>
      <text x="440" y="148" text-anchor="middle" fill="#7dd3fc" font-size="11">统一入口：MQTT 1883 · MQTTS 8883 · WS 8083 · WSS 8084</text>

      <!-- Load Balancer -> Replicant Nodes -->
      <g stroke="#7dd3fc" stroke-width="1.9" fill="none" marker-end="url(#ops-zh-arrow-sky)">
        <path d="M270 158 L170 218"/>
        <path d="M440 158 L440 218"/>
        <path d="M610 158 L710 218"/>
      </g>

      <!-- Layer 3: Replicant Layer -->
      <rect x="36" y="184" width="808" height="132" rx="16" fill="rgba(56,189,248,0.06)" stroke="rgba(56,189,248,0.55)" stroke-dasharray="6 4"/>
      <text x="56" y="206" fill="#38bdf8" font-size="12" font-weight="700">Replicant 节点层（弹性接入工作节点 · 可按流量水平扩缩容）</text>

      <g>
        <rect x="72" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="170" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-1</text>
        <text x="170" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">承接设备连接 · 本地路由副本</text>
        <text x="170" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">1883 / 8883 / 8083 / 8084</text>

        <rect x="342" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="440" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-2</text>
        <text x="440" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">承接设备连接 · 本地路由副本</text>
        <text x="440" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">1883 / 8883 / 8083 / 8084</text>

        <rect x="612" y="220" width="196" height="68" rx="12" fill="#0d1b30" stroke="#38bdf8" stroke-width="1.8"/>
        <text x="710" y="246" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Replicant-N</text>
        <text x="710" y="264" text-anchor="middle" fill="#7dd3fc" font-size="11">承接设备连接 · 本地路由副本</text>
        <text x="710" y="279" text-anchor="middle" fill="#94a3b8" font-size="10">随时横向新增 / 优雅排水缩容</text>
      </g>

      <!-- Direct message forwarding between Replicants (7900) -->
      <g stroke="#38bdf8" stroke-width="2.2" fill="none" marker-start="url(#ops-zh-arrow-cyan)" marker-end="url(#ops-zh-arrow-cyan)">
        <line x1="274" y1="254" x2="336" y2="254"/>
        <line x1="544" y1="254" x2="606" y2="254"/>
      </g>
      <text x="305" y="244" text-anchor="middle" fill="#38bdf8" font-size="10.5" font-weight="700">7900</text>
      <text x="575" y="244" text-anchor="middle" fill="#38bdf8" font-size="10.5" font-weight="700">7900</text>
      <text x="440" y="306" text-anchor="middle" fill="#7dd3fc" font-size="11" font-weight="600">7900 端口 · 跨节点消息直连转发（不经过 Core，避免中心瓶颈）</text>

      <!-- Sync arrows between Replicant Layer and Core Layer (7800) -->
      <g stroke="#34d399" stroke-width="1.9" stroke-dasharray="5 4" fill="none" marker-start="url(#ops-zh-arrow-emerald)" marker-end="url(#ops-zh-arrow-emerald)">
        <line x1="170" y1="322" x2="170" y2="360"/>
        <line x1="440" y1="322" x2="440" y2="360"/>
        <line x1="710" y1="322" x2="710" y2="360"/>
      </g>
      <rect x="275" y="328" width="330" height="24" rx="12" fill="#0b1220" stroke="rgba(52,211,153,0.6)"/>
      <text x="440" y="344" text-anchor="middle" fill="#6ee7b7" font-size="11" font-weight="700">7800 端口 · 同步路由表、SQL 规则与会话归属</text>

      <!-- Layer 4: Core Layer -->
      <rect x="36" y="366" width="808" height="132" rx="16" fill="rgba(0,214,143,0.06)" stroke="rgba(0,214,143,0.55)" stroke-dasharray="6 4"/>
      <text x="56" y="388" fill="#34d399" font-size="12" font-weight="700">Core 节点层（集群大脑 · 推荐 3 或 5 个节点组成高可用多数派）</text>

      <g>
        <rect x="72" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="#00d68f" stroke-width="2"/>
        <text x="170" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-1 (Leader)</text>
        <text x="170" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">全局配置 · 规则 · 黑名单</text>
        <text x="170" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800（集群内网）</text>

        <rect x="342" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="rgba(0,214,143,0.75)" stroke-width="1.6"/>
        <text x="440" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-2 (Follower)</text>
        <text x="440" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">状态副本 · 参与投票容错</text>
        <text x="440" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800（集群内网）</text>

        <rect x="612" y="402" width="196" height="68" rx="12" fill="#0a1f1c" stroke="rgba(0,214,143,0.75)" stroke-width="1.6"/>
        <text x="710" y="427" text-anchor="middle" fill="#f8fafc" font-size="14" font-weight="700">Core-3 (Follower)</text>
        <text x="710" y="445" text-anchor="middle" fill="#6ee7b7" font-size="11">状态副本 · 参与投票容错</text>
        <text x="710" y="460" text-anchor="middle" fill="#94a3b8" font-size="10">7800 / 17800（集群内网）</text>
      </g>

      <!-- Core consensus arrows (17800) -->
      <g stroke="#34d399" stroke-width="2" fill="none" marker-start="url(#ops-zh-arrow-emerald)" marker-end="url(#ops-zh-arrow-emerald)">
        <line x1="274" y1="436" x2="336" y2="436"/>
        <line x1="544" y1="436" x2="606" y2="436"/>
      </g>
      <text x="305" y="426" text-anchor="middle" fill="#34d399" font-size="10.5" font-weight="700">17800</text>
      <text x="575" y="426" text-anchor="middle" fill="#34d399" font-size="10.5" font-weight="700">17800</text>
      <text x="440" y="488" text-anchor="middle" fill="#6ee7b7" font-size="11" font-weight="600">17800 端口 · 集群状态共识与自动选主（3 节点可容忍 1 台宕机）</text>

      <!-- Legend -->
      <g font-size="11" fill="#cbd5e1">
        <line x1="120" y1="521" x2="152" y2="521" stroke="#7dd3fc" stroke-width="2.2"/>
        <text x="160" y="525">客户端接入流量 (1883/8883/8083/8084)</text>

        <line x1="408" y1="521" x2="440" y2="521" stroke="#38bdf8" stroke-width="2.2"/>
        <text x="448" y="525">节点间消息直连 (7900)</text>

        <line x1="615" y1="521" x2="647" y2="521" stroke="#34d399" stroke-width="2.2" stroke-dasharray="5 4"/>
        <text x="655" y="525">状态同步与共识 (7800/17800)</text>
      </g>
    </svg>
  </div>
  <figcaption>生产环境推荐 3 Core + N Replicant 拓扑：业务消息在 Replicant 之间直连转发，Core 仅负责低频、高可靠的控制状态协调。</figcaption>
</figure>

<div class="role-compare-grid">
  <div class="role-card is-core">
    <div class="role-card-head">
      <h3>Core 节点</h3>
      <span class="role-badge">集群大脑 · 状态协调</span>
    </div>
    <p>数量固定且少（推荐 <strong>3</strong> 或 <strong>5</strong> 台），负责全集群“账本”的一致性与高可用：</p>
    <ul>
      <li>维护全局路由表（哪个主题被哪台节点订阅）。</li>
      <li>管理会话唯一性（同一 Client ID 在集群内重连时自动踢掉旧连接）。</li>
      <li>同步 SQL 规则、黑名单、保留消息与集群成员列表。</li>
      <li>节点宕机时多数派自动选主（3 节点容忍 1 台，5 节点容忍 2 台）。</li>
    </ul>
  </div>

  <div class="role-card is-replicant">
    <div class="role-card-head">
      <h3>Replicant 节点</h3>
      <span class="role-badge">弹性接入 · 消息转发</span>
    </div>
    <p>数量按设备规模随时增减（<strong>N</strong> 台），专注承接海量连接与实时消息投递：</p>
    <ul>
      <li>通过四层负载均衡接收 MQTT / MQTTS / WS / WSS 设备长连接。</li>
      <li>本地持有一份只读的全局路由表副本，发布消息时本地极速查表。</li>
      <li>跨节点消息通过 <code>7900</code> 端口<strong>直连目标节点</strong>，不绕行 Core。</li>
      <li>无投票选主负担，业务高峰可直接加机器或通过 K8s HPA 自动扩容。</li>
    </ul>
  </div>
</div>

<h2 id="dep-message-flow">跨节点消息如何流转？</h2>
<p>假设<strong>设备 A</strong> 连在 <code>Replicant-1</code> 上，向主题 <code>factory/line1/temp</code> 发布温度数据；<strong>设备 B</strong> 连在 <code>Replicant-2</code> 上订阅了该主题。完整过程只需 4 步：</p>
<ol>
  <li><strong>订阅登记与全集群同步</strong>：设备 B 在 <code>Replicant-2</code> 发起订阅 → <code>Replicant-2</code> 通过 <code>7800</code> 端口告知 <code>Core</code> → <code>Core</code> 在多数派间完成状态复制（<code>17800</code>），并将最新路由更新推送给 <code>Replicant-1</code> 等所有节点（<code>7800</code>）。</li>
  <li><strong>设备发布消息</strong>：设备 A 通过 <code>1883 / 8883</code> 把消息发给 <code>Replicant-1</code>。</li>
  <li><strong>本地查路由（不访问 Core）</strong>：<code>Replicant-1</code> 直接查询本地路由副本，立刻发现 <code>Replicant-2</code> 上有匹配的订阅者。</li>
  <li><strong>跨节点直连投递</strong>：<code>Replicant-1</code> 通过 <code>7900</code> 端口把消息<strong>直接转发给</strong> <code>Replicant-2</code>，再由 <code>Replicant-2</code> 推送给设备 B。（如果订阅者就在同一台节点上，直接在内存里投递，无需跨网络。）</li>
</ol>
<div class="callout note">
  <strong class="callout-title">为什么这样设计更容易扩容？</strong>
  <p>哪怕你把 Replicant 从 2 台扩容到 20 台，Core 节点之间的协调规模依然只有 3 台，写压力不会随设备消息吞吐暴涨；而且某台 Replicant 宕机或发版重启时，完全不会影响 Core 的高可用状态，负载均衡器摘流后设备重连到健康节点即可继续工作。</p>
</div>

<h2 id="dep-ports">完整端口矩阵（8 端口）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>端口</th><th>配置键</th><th>用途</th><th>安全域</th></tr></thead>
    <tbody>
      <tr><td><code>1883</code></td><td><code>jmqx.broker.port</code></td><td>MQTT over TCP</td><td>公网 / LB</td></tr>
      <tr><td><code>8883</code></td><td><code>jmqx.broker.mqtts.port</code></td><td>MQTTS (TLS)</td><td>公网 / LB</td></tr>
      <tr><td><code>8083</code></td><td><code>jmqx.broker.websocket.port</code></td><td>MQTT over WS（路径 <code>/mqtt</code>）</td><td>公网 / LB</td></tr>
      <tr><td><code>8084</code></td><td><code>jmqx.broker.wss.port</code></td><td>MQTT over WSS (TLS)</td><td>公网 / LB</td></tr>
      <tr><td><code>7800</code></td><td><code>jmqx.cluster.core.port</code></td><td>集群状态同步</td><td>仅集群内网</td></tr>
      <tr><td><code>7900</code></td><td><code>jmqx.cluster.message.port</code></td><td>节点间消息转发</td><td>仅集群内网</td></tr>
      <tr><td><code>17800</code></td><td><code>jmqx.cluster.raft.serverId</code></td><td>集群共识与自动选主</td><td>仅 Core 内网</td></tr>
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
  <p><code>jmqx.cluster.raft.serverId</code> 必须填写其他 Core 节点可路由到的真实 IP 或 FQDN，<strong>绝对不能</strong>使用 <code>0.0.0.0</code>。<code>routeShards</code> 与 <code>sessionShards</code> 同时设为 <code>0</code> 时会退化为单一未分片的共识组；生产环境建议保持默认 <code>4</code> 个状态分片以分散写入压力。</p>
</div>

<h2 id="dep-tls">启用 MQTTS (8883) 与 WSS (8884) TLS</h2>
<p>MQTTS 与 WSS 共用同一组 PEM 证书配置，请确保私钥文件仅对运行 JMQX 的系统用户可读：</p>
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
<h2 id="k8s-helm">Helm Chart 安装（推荐）</h2>
<p>官方 Chart 位于 <a href="https://github.com/lcwSeven/jmqx/tree/master/deploy/helm/jmqx" target="_blank" rel="noreferrer noopener">deploy/helm/jmqx ↗</a>，每次发版自动推送 OCI 制品至 GHCR。默认部署 Core StatefulSet、Replicant Deployment、Headless/MQTT/Admin Service、非特权安全基线（<code>fsGroup: 1000</code>、<code>RuntimeDefault</code> seccomp），并可选开启 Secret、HPA、PDB 与 Prometheus <code>ServiceMonitor</code>。</p>
<div class="code-block">
  <div class="code-head"><span>bash</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 从 GHCR OCI 直接安装
helm install jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 \\
  -n jmqx --create-namespace \\
  --set pdb.enabled=true \\
  --set serviceMonitor.enabled=true \\
  --set replicant.autoscaling.enabled=true

# 安全访问管理控制台（默认 ClusterIP 不暴露公网）
kubectl -n jmqx port-forward svc/jmqx-admin 18081:18081

# 升级与回滚
helm upgrade jmqx oci://ghcr.io/lcwseven/charts/jmqx --version 1.2.0 -n jmqx -f my-values.yaml
helm rollback jmqx 1 -n jmqx</code></pre>
</div>

<h3>常用 <code>values.yaml</code> 参数参考</h3>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>参数</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>image.repository</code> / <code>tag</code></td><td><code>ghcr.io/lcwseven/jmqx</code> / Chart 版本</td><td>容器镜像仓库与版本覆盖</td></tr>
      <tr><td><code>jvm.heap</code> / <code>extraOpts</code></td><td><code>2g</code> / 空</td><td>JVM 堆内存（默认启用 ZGC 与紧凑对象头）</td></tr>
      <tr><td><code>admin.username</code> / <code>password</code> / <code>existingSecret</code></td><td><code>admin</code> / 空 / 空</td><td>控制台凭据（未设置时首次启动自动生成随机密码）</td></tr>
      <tr><td><code>core.replicas</code> / <code>routeShards</code> / <code>sessionShards</code></td><td><code>3</code> / <code>4</code> / <code>4</code></td><td>Core 副本数与 Multi-Raft 状态分片数</td></tr>
      <tr><td><code>core.durability</code> / <code>persistence.size</code></td><td><code>balanced</code> / <code>50Gi</code></td><td>Core 本地持久化策略与 PVC 容量</td></tr>
      <tr><td><code>replicant.enabled</code> / <code>replicas</code> / <code>durability</code></td><td><code>true</code> / <code>2</code> / <code>memory_first</code></td><td>接入层副本数与落盘策略</td></tr>
      <tr><td><code>replicant.autoscaling.*</code></td><td><code>enabled: false</code>（<code>2~20</code>，CPU <code>70%</code>）</td><td>Replicant HPA 自动扩缩容配置</td></tr>
      <tr><td><code>mqttService.type</code></td><td><code>LoadBalancer</code></td><td>暴露 MQTT/MQTTS/WS/WSS（<code>1883/8883/8083/8084</code>）的 Service 类型</td></tr>
      <tr><td><code>pdb.enabled</code></td><td><code>false</code></td><td>启用 PodDisruptionBudget（<code>coreMinAvailable: 2</code>，<code>replicantMinAvailable: 1</code>）</td></tr>
      <tr><td><code>serviceMonitor.enabled</code></td><td><code>false</code></td><td>创建 Prometheus Operator <code>ServiceMonitor</code>（采集周期 <code>15s</code>）</td></tr>
    </tbody>
  </table>
</div>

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

<h2 id="k8s-dns"><code>dns://</code> 动态集群发现</h2>
<p>Replicant 与 Core 均通过 <code>-Djmqx.cluster.coreEndpoints=dns://jmqx-core-headless:7800</code> 解析 Headless Service A 记录自动发现全部 Core 节点；同时，集群成员心跳每 5 秒续约一次租约（TTL 15 秒）并动态刷新节点间消息转发地址表，无需人工维护静态 <code>nodeEndpoints</code>。</p>

<h2 id="k8s-drain">零中断滚动发布与优雅排水时序</h2>
<ol>
  <li><strong>触发排水</strong>：Pod 收到终止信号前，Kubernetes 执行 <code>lifecycle.preStop</code> 调用 <code>POST http://127.0.0.1:18081/api/v2/node/drain</code>（默认 <code>500 conn/s</code>）。</li>
  <li><strong>摘除流量</strong>：排水标记置位后，<code>GET /readyz</code> 立即返回 <code>HTTP 503 {"status":"DRAINING","remainingSessions":...}</code>，新 <code>CONNECT</code> 返回 Server Unavailable，负载均衡器随即停止导入新流量。</li>
  <li><strong>平滑迁移</strong>：节点按设定速率分批向存量 MQTT 5.0 连接下发 <code>DISCONNECT(0x8B)</code>，引导客户端平滑重连至健康节点，避免瞬时重连风暴。</li>
  <li><strong>集群通知</strong>：心跳将 <code>draining=true</code> 同步给全集群；待连接归零或 <code>terminationGracePeriodSeconds: 90</code> 结束前进程安全退出。</li>
</ol>
<div class="code-block">
  <div class="code-head"><span>手动触发与进度查询</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># ADMIN_PASSWORD 为管理员口令：首次启动随机生成并打印在日志中，或用 -Djmqx.admin.auth.password 指定
curl -u admin:\$ADMIN_PASSWORD -X POST http://127.0.0.1:18081/api/v2/node/drain \\
  -H 'Content-Type: application/json' -d '{"ratePerSecond":500}'

curl -u admin:\$ADMIN_PASSWORD http://127.0.0.1:18081/api/v2/node/drain
# {"draining":true,"initialSessions":12000,"remainingSessions":4300,"ratePerSecond":500,...}</code></pre>
</div>
`
  },
  {
    id: "observability",
    group: "部署、集群与运维",
    title: "监控告警、REST API v2 与控制台",
    breadcrumb: "部署、集群与运维 / Observability & API v2",
    lead: "开箱提供 Prometheus 指标采集端点、可直接导入的 Grafana 监控大盘（deploy/monitoring/grafana-dashboard.json）、Alertmanager 告警规则、REST API v2 以及内嵌 Web 管理控制台。",
    source: "deploy/monitoring/prometheus-servicemonitor.yaml",
    html: `
<h2 id="obs-metrics">Prometheus 核心指标清单（<code>/metrics</code>）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>指标名</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx_connections_active</code></td><td>当前活跃 TCP / WS 连接数</td></tr>
      <tr><td><code>jmqx_sessions_active</code></td><td>当前在线会话数</td></tr>
      <tr><td><code>jmqx_bytes_inbound</code> / <code>jmqx_bytes_outbound</code></td><td>累计入站 / 出站字节数（建议用 <code>rate(...[1m])</code>）</td></tr>
      <tr><td><code>jmqx_retained_entries</code> / <code>bytes</code> / <code>evicted</code></td><td>Retained 消息条数、占用字节与累计驱逐数</td></tr>
      <tr><td><code>jmqx_security_auth_success</code> / <code>failure</code> / <code>error</code></td><td>连接认证成功、拒绝与后端异常数</td></tr>
      <tr><td><code>jmqx_security_acl_allow</code> / <code>deny</code></td><td>发布 ACL 放行与拒绝数</td></tr>
      <tr><td><code>jmqx_cluster_members_active</code></td><td>当前租约有效的集群成员数</td></tr>
      <tr><td><code>jmqx_cluster_forward_dispatched</code> / <code>jmqx_cluster_forward_dropped</code> / <code>jmqx_cluster_forward_queue_size</code></td><td>跨节点异步转发已派发数、丢弃数与当前队列积压</td></tr>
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

<h2 id="obs-api">REST API v2 全量接口（Basic Auth 或 Bearer Token）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>方法</th><th>路径</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/status</code></td><td>节点 ID、角色、JDK 版本、连接/会话、堆内存、排水状态、规则数</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/cluster/members</code></td><td>活跃集群成员租约列表</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/rules</code></td><td>全部规则与匹配/Sink 指标（<code>evaluated/matched/failed/delivered/dropped/deadLetter</code>）</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/rules</code></td><td>校验 SQL、创建/更新规则并在集群内复制持久化</td></tr>
      <tr><td><span class="method-badge delete">DELETE</span></td><td><code>/api/v2/rules/{id}</code></td><td>删除规则并释放其 Sink 资源（全集群同步）</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/node/drain</code></td><td>查询排水进度与剩余会话数</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/node/drain</code></td><td>按指定速率启动优雅排水</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/traces</code></td><td>查询全部活跃与已结束的日志追踪规则</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/traces</code></td><td>创建追踪规则（<code>type</code>：<code>clientid</code> / <code>topic</code> / <code>ip</code>，<code>durationMinutes</code>，<code>payloadFormat</code>）</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/traces/{name}</code></td><td>查询指定追踪规则摘要</td></tr>
      <tr><td><span class="method-badge get">GET</span></td><td><code>/api/v2/traces/{name}/logs</code></td><td>检索捕获的追踪事件（支持 <code>search</code>、<code>event</code>、<code>limit</code>）</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/traces/{name}/stop</code></td><td>停止指定追踪规则</td></tr>
      <tr><td><span class="method-badge post">POST</span></td><td><code>/api/v2/traces/{name}/clear</code></td><td>清空指定追踪规则缓存日志</td></tr>
      <tr><td><span class="method-badge delete">DELETE</span></td><td><code>/api/v2/traces/{name}</code></td><td>删除追踪规则及其缓存事件</td></tr>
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
  "ruleCount": 3,
  "activeTraces": 1
}</code></pre>
</div>

<h2 id="obs-trace">实时日志追踪（<code>/api/v2/traces</code>）</h2>
<p>无需调低全局日志级别即可精准定位异常设备或路由问题。追踪规则支持按 <code>clientid</code>、<code>topic</code> 或 <code>ip</code> 过滤，带时长上限（默认 30 分钟，最长 7 天），并支持 <code>text</code> / <code>hex</code> 载荷格式：</p>
<div class="code-block">
  <div class="code-head"><span>创建并检索追踪规则</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 1. 对指定客户端开启 15 分钟日志追踪
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/traces \\
  -H 'Content-Type: application/json' \\
  -d '{"name":"debug-dev-01","type":"clientid","filter":"dev-01","durationMinutes":15,"payloadFormat":"text"}'

# 2. 获取最近匹配的追踪事件
curl -u admin:"$ADMIN_PASSWORD" "http://127.0.0.1:18081/api/v2/traces/debug-dev-01/logs?limit=100"

# 3. 排查完毕后停止并删除规则
curl -u admin:"$ADMIN_PASSWORD" -X POST http://127.0.0.1:18081/api/v2/traces/debug-dev-01/stop
curl -u admin:"$ADMIN_PASSWORD" -X DELETE http://127.0.0.1:18081/api/v2/traces/debug-dev-01</code></pre>
</div>

<h2 id="obs-console">内嵌 Web 管理控制台（<code>/admin/</code>）</h2>
<p>REST API v2 完整契约见 <a href="https://github.com/lcwSeven/jmqx/blob/master/docs/openapi.yaml" target="_blank" rel="noreferrer noopener">docs/openapi.yaml（OpenAPI 3.0.3）↗</a>。</p>
<p>访问 <code>http://&lt;node&gt;:18081/admin/</code>，除集群概览、客户端、黑名单、Auth/ACL、内置用户与桥接管理外，控制台还提供三个专用运维页面：</p>
<ul>
  <li><strong>SQL 规则引擎</strong>：可视化管理全部规则、实时查看 <code>eval / match / fail</code> 与各 Sink 的 <code>delivered / dropped / dlq</code> 指标，提供 <code>republish / webhook / kafka / jdbc / log</code>（及自定义 SPI）动态表单。</li>
  <li><strong>日志追踪</strong>：按 Client ID、Topic 或 IP 创建临时追踪规则，实时检索筛选 MQTT 事件并支持清空与删除。</li>
  <li><strong>节点运维</strong>：实时展示节点状态卡片、活跃集群成员租约表，以及带二次确认弹窗的优雅排水控制台。</li>
</ul>
`
  },
  {
    id: "failure-drill",
    group: "部署、集群与运维",
    title: "集群故障演练与排障手册",
    breadcrumb: "部署、集群与运维 / Failure Drill & FAQ",
    lead: "提供 4 套可直接执行的生产级故障演练 SOP，以及 SRE 与平台运维高频问题排查清单。",
    source: "docs/05-cluster-failure-drill.md",
    html: `
<h2 id="drill-sops">4 套标准故障演练 SOP</h2>
<h3>演练 1：Core Leader 进程强制终止（验证自动选主）</h3>
<ol>
  <li>准备 3 Core + 2 Replicant 集群，记录当前各节点的 <code>GET /api/v2/cluster/members</code> 输出。</li>
  <li>强制停止当前担任 Leader 的 Core 节点，观察日志中其余 2 个节点在 <code>electionTimeoutMs</code>（默认 <code>1000ms</code>）内完成新 Leader 选举。</li>
  <li>在 Replicant 上持续发起订阅与 <code>POST /api/v2/rules</code>，确认写入仍可正常提交。</li>
</ol>
<h3>演练 2：单 Core 离线重启追平</h3>
<p>重新拉起被停止的 Core 节点，确认该节点自动从集群追平最新状态与快照，且原有规则、保留消息与持久化会话均保持一致。</p>
<h3>演练 3：Replicant 短时断链与自动恢复</h3>
<p>隔离某台 Replicant 与 Core 的 <code>7800</code> 端口 5 秒（小于默认 <code>nodeDownCleanupDelayMs=15000</code>），恢复网络后观察该节点自动重连并从断点位置无损追平，全局路由无需重建。</p>
<h3>演练 4：优雅排水无损迁移</h3>
<p>压测保持 5k MQTT 5.0 连接在线，调用 <code>POST /api/v2/node/drain</code>，验证 <code>/readyz</code> 切换为 <code>503</code>，存量客户端平稳迁往其他健康节点且无大量连接错误。</p>

<h2 id="drill-faq">高频排障 FAQ</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>现象</th><th>原因与处理方案</th></tr></thead>
    <tbody>
      <tr><td>启动报 <code>Unable to make field ... ArrayList.elementData accessible</code></td><td>JVM 缺少反射开放参数，补齐 <code>--add-opens=java.base/java.util=ALL-UNNAMED --add-opens=java.base/java.lang=ALL-UNNAMED</code>。</td></tr>
      <tr><td>持久化存储抛 <code>LOCK: No locks available</code></td><td>同一本地数据目录被多个 JMQX 进程同时打开。请为每个节点配置独立的数据目录或独立的 Kubernetes PVC（参见部署清单中的存储路径配置）。</td></tr>
      <tr><td>共享订阅消费者收不到消息</td><td>依次检查：① 格式是否为 <code>$share/{group}/{filter}</code>；② topic 是否匹配；③ ACL 是否放行 <code>SUBSCRIBE</code> 与 <code>PUBLISH</code>；④ 消费者连接是否正常可写；⑤ 集群状态分片是否已选出 Leader。</td></tr>
      <tr><td>如何确认 Linux 已启用 <code>io_uring</code> / <code>epoll</code></td><td>查看启动日志中的网络传输模式探测输出；或显式传入 <code>-Djmqx.transport.type=io_uring</code> / <code>epoll</code>。</td></tr>
      <tr><td>规则更新返回 HTTP <code>400</code></td><td>规则 SQL 校验未通过（如缺少 <code>FROM "topicFilter"</code> 或主题未加引号），按响应体 <code>message</code> 修正即可，不会影响运行中的规则。</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
