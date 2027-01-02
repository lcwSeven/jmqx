export const PROTOCOL_CHAPTERS = [
  {
    id: "features",
    group: "MQTT 协议与核心能力",
    title: "MQTT 3.1.1 & 5.0 协议特性",
    breadcrumb: "MQTT 协议与核心能力 / 协议特性",
    lead: "JMQX 完整兼容 MQTT 3.1.1 并支持核心 MQTT 5.0 特性，覆盖可靠投递、会话恢复、流量控制、主题别名、订阅选项、属性透传与遗嘱消息，让设备端与服务端开发更简单、可控。",
    source: "jmqx-app/src/main/resources/config/broker.yaml",
    html: `
<h2 id="mqtt-matrix">协议能力矩阵</h2>
<p>下表从开发者视角汇总了 JMQX 支持的主要协议能力、版本差异以及常见使用场景：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>特性</th><th>MQTT 3.1.1</th><th>MQTT 5.0</th><th>作用与使用场景</th></tr></thead>
    <tbody>
      <tr><td>QoS 0 / 1 / 2</td><td>✓</td><td>✓</td><td>按业务可靠性选择：遥测用 QoS 0，指令/状态用 QoS 1，关键事务用 QoS 2；可通过 <code>jmqx.broker.maxQos</code>（默认 <code>2</code>）限制全局上限</td></tr>
      <tr><td>Clean Start 与会话过期</td><td>Clean Session</td><td>✓</td><td>控制断线后是否保留订阅与离线消息；MQTT 5.0 支持设为 <code>0</code>（立即清理）、有限秒数或 <code>0xFFFFFFFF</code>（永不过期）</td></tr>
      <tr><td>服务端分配 Client ID</td><td>—</td><td>✓</td><td>客户端以空 <code>clientId</code> 连接时自动生成唯一 ID 并随 <code>CONNACK</code> 返回，适合临时订阅者或测试工具</td></tr>
      <tr><td>动态心跳 KeepAlive</td><td>✓</td><td>✓</td><td>自动按客户端协商心跳的 1.5 倍（向上取整）检测失联连接，兼顾省电与快速掉线感知</td></tr>
      <tr><td>主题别名（Topic Alias）</td><td>—</td><td>✓</td><td>用短整数替代重复的长主题名（每连接默认最多 64 个），显著降低窄带/蜂窝网络流量</td></tr>
      <tr><td>接收上限（Receive Maximum）</td><td>—</td><td>✓</td><td>按客户端声明的并发窗口控制 QoS 1/2 投递节奏；超出窗口的消息自动排队并在收到确认后顺序补发，防止压垮慢设备</td></tr>
      <tr><td>最大报文大小（Maximum Packet Size）</td><td>—</td><td>✓</td><td>自动跳过超过客户端声明上限的下行报文，保护内存受限的嵌入式设备</td></tr>
      <tr><td>遗嘱延迟（Will Delay Interval）</td><td>—</td><td>✓</td><td>网络短暂抖动时延迟发送离线告警，设备在窗口期内重连即可自动取消误报</td></tr>
      <tr><td>消息过期（Message Expiry Interval）</td><td>—</td><td>✓</td><td>为离线消息和保留消息设置 TTL，避免设备重连后收到早已失效的旧指令或旧读数</td></tr>
      <tr><td>订阅选项（NL / RAP / RH / SubId）</td><td>—</td><td>✓</td><td>精细控制是否回投给自己、是否保留 <code>retain</code> 标记、新订阅如何获取保留消息，以及用订阅标识符区分匹配规则</td></tr>
      <tr><td>应用属性透传</td><td>—</td><td>✓</td><td>原样转发 <code>User Properties</code>、<code>Payload Format Indicator</code>、<code>Content Type</code>、<code>Response Topic</code> 与 <code>Correlation Data</code>，方便实现请求/响应与链路追踪</td></tr>
      <tr><td>断开原因码（Reason Code）</td><td>断开不发遗嘱</td><td>✓</td><td>支持用 <code>0x04</code>（带遗嘱断开）主动触发遗嘱通知；节点维护排水时会向客户端下发 <code>0x8B</code>（服务器正在关闭），提示客户端重连到其他节点</td></tr>
    </tbody>
  </table>
</div>

<h2 id="mqtt-will">遗嘱消息（Will Message）与延迟触发</h2>
<p>遗嘱消息适合实现设备“异常离线告警”。客户端在连接时预先登记一条消息（主题、载荷、QoS、是否保留），当连接意外中断时由 Broker 代为发布。默认情况下 <code>jmqx.will.persist.enabled=true</code>，已登记的遗嘱会自动写入内置本地持久化存储。</p>
<ul>
  <li><strong>正常断开</strong>：MQTT 3.1.1 发送 <code>DISCONNECT</code>，或 MQTT 5.0 发送原因码 <code>0x00</code> 时，视为预期下线，Broker 不会发布遗嘱并会清理登记记录。</li>
  <li><strong>异常断线或带遗嘱断开（<code>0x04</code>）</strong>：若设置了 <code>Will Delay Interval</code>，实际延迟取 <code>min(Will Delay, Session Expiry)</code>；如果设备在延迟窗口内重新连上，待发遗嘱会被立即取消，从而减少弱网抖动造成的误告警。</li>
  <li><strong>载荷大小保护</strong>：遗嘱载荷超过 <code>jmqx.broker.maxWillPayloadBytes</code>（默认 <code>1 MB</code>）时，连接会在握手阶段直接被拒绝，避免单个客户端占用过多资源。</li>
</ul>
<div class="code-block">
  <div class="code-head"><span>bash（mosquitto_sub 示例：注册延迟遗嘱）</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>mosquitto_sub -h 127.0.0.1 -p 1883 -i gw-01 -V mqttv5 -c \\
  -D connect session-expiry-interval 300 \\
  --will-topic 'devices/gw-01/status' \\
  --will-payload '{"online":false}' \\
  --will-qos 1 --will-retain \\
  -D will will-delay-interval 30 \\
  -t 'devices/gw-01/cmd'</code></pre>
</div>

<h2 id="mqtt-subopts">MQTT 5.0 订阅选项语义</h2>
<p>使用 MQTT 5.0 时，可以在订阅时通过以下选项精确控制消息投递行为：</p>
<ul>
  <li><strong><code>No Local (NL=1)</code></strong>：当发布者与订阅者是同一个 <code>clientId</code> 时不回投给自己，适合双向同步主题避免消息回环。该订阅选项始终生效；另有全局开关 <code>jmqx.broker.publish.noLocalEnabled</code>（默认 <code>false</code>）可对所有客户端强制抑制回环——这不是 MQTT 标准行为，仅在依赖旧行为时开启。</li>
  <li><strong><code>Retain As Published (RAP=1)</code></strong>：转发消息时保留原发布报文的 <code>retain</code> 标记位；设为 <code>0</code> 时，正常实时转发的消息会将 <code>retain</code> 置为 <code>false</code>，便于区分“实时新消息”和“历史保留状态”。</li>
  <li><strong><code>Retain Handling (RH)</code></strong>：<code>0</code> = 每次 <code>SUBSCRIBE</code> 都下发匹配的保留消息；<code>1</code> = 仅在首次创建该订阅时下发；<code>2</code> = 从不下发保留消息。</li>
  <li><strong><code>Subscription Identifier</code></strong>：为订阅绑定一个数字 ID 并随会话持久化，Broker 投递匹配消息时会带回该 ID，方便客户端按不同业务分支分发。</li>
</ul>

<div class="callout note">
  <strong class="callout-title">同 Client ID 重连时的会话保护</strong>
  <p>MQTT 规定同一 <code>clientId</code> 同时只保留一个有效连接。设备在弱网下重连挤掉旧连接时，旧连接的延迟断连事件不会误删新连接的在线状态和订阅关系。</p>
</div>
`
  },
  {
    id: "routing-shared",
    group: "MQTT 协议与核心能力",
    title: "主题路由、共享订阅与保留消息",
    breadcrumb: "MQTT 协议与核心能力 / 主题、共享订阅与保留消息",
    lead: "了解 MQTT 主题命名与通配符规则，使用共享订阅为后端消费组做水平负载均衡，并通过保留消息让新上线客户端立即获取设备最新状态。",
    source: "jmqx-app/src/main/resources/config/retained.yaml",
    html: `
<h2 id="route-two-tier">主题结构与通配符（<code>+</code>、<code>#</code>）</h2>
<p>MQTT 主题是以斜杠 <code>/</code> 分隔的 UTF-8 层级字符串，大小写敏感，发布消息时不能包含通配符；订阅端则可以使用两种通配符一次匹配多个主题：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>通配符</th><th>含义</th><th>示例订阅</th><th>匹配示例</th></tr></thead>
    <tbody>
      <tr><td>无（精确主题）</td><td>只匹配完全相同的主题</td><td><code>factory/line1/temp</code></td><td>匹配 <code>factory/line1/temp</code>，不匹配 <code>factory/line1/humidity</code></td></tr>
      <tr><td><code>+</code>（单层通配符）</td><td>匹配任意<strong>单个</strong>层级</td><td><code>factory/+/temp</code></td><td>匹配 <code>factory/line1/temp</code>、<code>factory/line2/temp</code>，不匹配 <code>factory/line1/a/temp</code></td></tr>
      <tr><td><code>#</code>（多层通配符）</td><td>匹配当前层级及其下<strong>所有</strong>子层级，必须位于主题末尾</td><td><code>factory/line1/#</code></td><td>匹配 <code>factory/line1</code>、<code>factory/line1/temp</code>、<code>factory/line1/a/b</code></td></tr>
    </tbody>
  </table>
</div>
<p>普通订阅采用扇出（广播）语义：只要订阅过滤器与消息主题匹配，每个订阅者都会收到一份独立副本。单个客户端默认最多可创建 <code>1000</code> 条订阅（<code>jmqx.broker.maxSubscriptionsPerClient</code>）。</p>

<h2 id="route-zerocopy">主题设计实践与性能建议</h2>
<p>良好的主题结构能同时降低管理复杂度并提升投递效率：</p>
<ul>
  <li><strong>从粗到细分层</strong>：按 <code>{业务或租户}/{区域或产线}/{设备ID}/{消息类型}</code> 组织，例如 <code>prod/east/gw-1024/telemetry</code>，方便按层级做 ACL 授权和通配符订阅。</li>
  <li><strong>不要以 <code>/</code> 开头</strong>：<code>/devices/01</code> 会额外产生一个空的根层级，容易与 <code>devices/01</code> 混淆。</li>
  <li><strong>避免高频发布到过宽泛的 <code>#</code> 订阅</strong>：后端尽量订阅精准前缀（如 <code>prod/east/+/telemetry</code>），避免单个消费者订阅全站 <code>#</code> 导致带宽打满。</li>
  <li><strong>区分上行与下行方向</strong>：常见做法是将状态上报放在 <code>devices/{id}/state</code>，控制指令放在 <code>devices/{id}/cmd</code>，便于设置差异化权限与 QoS。</li>
  <li><strong>将高频静态维度放进主题，动态数据放进载荷</strong>：主题里不要塞时间戳或随机流水号，避免产生海量一次性订阅或保留消息。</li>
</ul>

<h2 id="route-shared">共享订阅负载均衡（<code>$share/{group}/{topic}</code>）</h2>
<p>当后端需要多台服务共同消费同一批设备数据时，普通订阅会让每台服务收到重复消息；改用共享订阅 <code>$share/{group}/{topicFilter}</code> 后，同一组（<code>group</code>）内的消费者会以轮询方式共同分担消息，每条消息只会被组内<strong>一个</strong>消费者收到。</p>
<ul>
  <li><strong>不同消费组互不影响</strong>：例如 <code>$share/db-writers/sensors/+/data</code> 与 <code>$share/alerts/sensors/+/data</code> 会各自收到完整的消息流，组内再做负载均衡。</li>
  <li><strong>单组规模上限</strong>：通过 <code>jmqx.shared.maxSubscribersPerGroup</code>（默认 <code>1000</code>）限制每个共享组最多允许加入的消费者数量。</li>
  <li><strong>慢消费者自动摘除</strong>：如果某个消费者连续多次写入背压/不可写，次数达到 <code>jmqx.shared.slowConsumerStrikeThreshold</code>（默认 <code>3</code>）后会被自动移出调度列表，防止拖慢整个消费组。</li>
</ul>
<div class="code-block">
  <div class="code-head"><span>bash（启动两个后端消费者共享消费）</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 消费者 A
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-a -t '$share/workers/sensors/+/data' -v

# 消费者 B
mosquitto_sub -h 127.0.0.1 -p 1883 -i worker-b -t '$share/workers/sensors/+/data' -v</code></pre>
</div>

<h2 id="route-retained">保留消息（Retained Messages）与容量限制</h2>
<p>发布消息时将 <code>retain=true</code> 设为保留消息后，JMQX 会为该主题保存最新的一条消息。之后任何新订阅匹配到该主题的客户端（除非 MQTT 5.0 订阅选项设了 <code>RH=2</code>），都会立即收到这条最新状态，无需等待设备下一次上报。</p>
<ul>
  <li><strong>常见用途</strong>：设备在线/离线状态、固件目标版本、网关最新配置快照。</li>
  <li><strong>删除保留消息</strong>：向同一个主题发送一条载荷为空且 <code>retain=true</code> 的消息即可清除。</li>
  <li><strong>自动过期</strong>：配合 MQTT 5.0 <code>Message Expiry Interval</code> 使用时，过期保留消息会在读取时自动清理，不会再下发给新订阅者。</li>
</ul>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>配置项</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>jmqx.retained.enabled</code></td><td><code>true</code></td><td>是否全局启用保留消息功能</td></tr>
      <tr><td><code>jmqx.retained.maxEntries</code></td><td><code>100000</code></td><td>允许缓存的保留消息最大条数</td></tr>
      <tr><td><code>jmqx.retained.maxBytes</code></td><td><code>268435456</code>（256 MB）</td><td>保留消息占用的总字节上限</td></tr>
      <tr><td><code>jmqx.retained.maxPayloadBytes</code></td><td><code>1048576</code>（1 MB）</td><td>单条保留消息允许的最大载荷字节数</td></tr>
      <tr><td><code>jmqx.retained.overflowStrategy</code></td><td><code>evict_lru</code></td><td>达到上限时的处理策略：<code>evict_lru</code>（淘汰最久未使用）或 <code>reject_new</code>（拒绝新增）</td></tr>
    </tbody>
  </table>
</div>
`
  },
  {
    id: "storage-session",
    group: "MQTT 协议与核心能力",
    title: "消息持久化与离线会话",
    breadcrumb: "MQTT 协议与核心能力 / 持久化与离线会话",
    lead: "JMQX 内置本地持久化存储，无需部署外部数据库即可在重启后保留离线消息、持久会话、QoS 状态、保留消息、遗嘱消息、SQL 规则和内置用户凭据。",
    source: "jmqx-app/src/main/resources/config/retained.yaml",
    html: `
<h2 id="st-unified">自动持久化的数据与本地存储目录</h2>
<p>在默认的 <code>balanced</code> 耐久性模式下，以下数据会自动写入节点本地数据目录并在进程重启后恢复，运维无需额外部署数据库：</p>
<ul>
  <li><strong>离线消息队列</strong>：持久会话客户端断线期间收到的未过期消息。</li>
  <li><strong>持久会话与订阅关系</strong>：客户端的订阅列表以及完整的 MQTT 5.0 订阅选项（NL / RAP / RH / Subscription Identifier）。</li>
  <li><strong>QoS 1 / 2 在途状态</strong>：尚未完成确认握手的出站/入站消息状态，避免重启后丢失或误重复。</li>
  <li><strong>保留消息（Retained）</strong>：每个主题最新一条带 <code>retain=true</code> 的消息及其过期时间。</li>
  <li><strong>遗嘱消息（Will）</strong>：启用 <code>jmqx.will.persist.enabled=true</code>（默认）时保存的设备遗嘱及其延迟/过期参数。</li>
  <li><strong>SQL 规则定义</strong>：通过控制台或 API 创建的规则会在重启后自动加载生效。</li>
  <li><strong>内置认证用户</strong>：内置用户名与加密后的凭据数据。</li>
</ul>
<p>所有数据集中存放在同一个本地目录中，默认路径为 <code>data/jmqx-rocksdb</code>，可通过启动参数或 YAML 配置 <code>jmqx.storage.rocksdb.path</code> 修改。</p>

<h2 id="st-cfs">Clean Start 与会话过期策略</h2>
<p>设备断线或 Broker 重启后，是否保留订阅和离线消息取决于连接参数：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>连接设置</th><th>断开 / 重启后的行为</th><th>适用设备</th></tr></thead>
    <tbody>
      <tr><td><code>cleanStart=true</code> 且 <code>sessionExpiry=0</code></td><td>不保留历史会话与离线消息；重连时自动清空该客户端之前的订阅与积压消息，<code>CONNACK</code> 返回 <code>sessionPresent=false</code></td><td>只关心实时数据的仪表盘、临时调试客户端</td></tr>
      <tr><td><code>cleanStart=false</code> 且 <code>sessionExpiry &gt; 0</code>（有限秒数）</td><td>断开后继续保留订阅并在限定时间内缓存离线消息；期限内重连返回 <code>sessionPresent=true</code> 并按序补发未过期消息，到期未连则自动清理</td><td>偶发断网的网关、需要省电休眠的传感器</td></tr>
      <tr><td><code>cleanStart=false</code> 且 <code>sessionExpiry=0xFFFFFFFF</code></td><td>会话永不过期（MQTT 3.1.1 下等效于 <code>cleanSession=false</code>），直到客户端以 <code>cleanStart=true</code> 重连或管理员主动清理</td><td>绝不能漏掉下行指令的关键控制器</td></tr>
    </tbody>
  </table>
</div>
<div class="callout tip">
  <strong class="callout-title">MQTT 5.0 推荐做法</strong>
  <p>避免为大量一次性或随时可能下线的设备设置永不过期会话。建议为持久会话设置合理的 <code>Session Expiry Interval</code>（例如 1 小时或 24 小时），防止僵尸客户端长期占用磁盘空间。</p>
</div>

<h2 id="st-durability">选择耐久性模式（<code>jmqx.storage.durability</code>）</h2>
<p>JMQX 提供三档耐久性模式，帮助你在吞吐性能与断电安全之间做权衡（不区分大小写）：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>模式</th><th>落盘行为</th><th>吞吐 vs. 断电安全</th><th>推荐场景</th></tr></thead>
    <tbody>
      <tr><td><code>memory_first</code></td><td>跳过非关键磁盘写入；QoS 1/2、遗嘱、离线队列与会话仅保存在内存中</td><td>最高吞吐、最低延迟；进程重启或断电会丢失上述内存状态</td><td>无状态 Replicant 接入节点、极限性能压测</td></tr>
      <tr><td><code>balanced</code>（默认）</td><td>异步写入本地持久化存储，不强制每次写入立即刷盘</td><td>兼顾高吞吐与重启安全；正常重启不丢数据，仅在整机突然断电时可能丢失极短时间窗内的最新写入</td><td>绝大多数生产 Core 节点与单机部署</td></tr>
      <tr><td><code>strict</code></td><td>每次写入都强制同步落盘</td><td>最高断电安全性，写延迟相对更高、吞吐较低</td><td>金融、政企、强合规等零容忍丢失场景</td></tr>
    </tbody>
  </table>
</div>
<p>除耐久性模式外，还可以通过 <code>jmqx.storage.async.*</code> 调整异步持久化写队列的缓冲能力：</p>
<ul>
  <li><code>jmqx.storage.async.enabled</code>（默认 <code>true</code>）：是否异步提交非关键持久化写入。</li>
  <li><code>jmqx.storage.async.queueCapacity</code>（默认 <code>20000</code>）：异步写队列最大待处理任务数。</li>
  <li><code>jmqx.storage.async.workerCount</code>（默认 <code>2</code>）：后台写盘工作线程数。</li>
  <li><code>jmqx.storage.async.enqueueTimeoutMs</code>（默认 <code>2</code>）：队列满时的短暂等待上限（毫秒）。</li>
</ul>

<h2 id="st-mqueue">离线消息队列、容量保护与目录备份</h2>
<h3>离线队列容量与溢出策略</h3>
<p>每个持久会话都拥有独立的离线与流控缓冲队列，默认上限为 <strong><code>1000</code> 条消息</strong>。当设备长期离线或消费过慢导致队列已满时，默认采用 <strong><code>DROP_OLDEST</code></strong>（丢弃最旧消息并保留最新数据），系统内部同时支持 <code>DROP_NEWEST</code>（丢弃新消息）和 <code>DISCONNECT</code>（断开连接）。设备以 <code>cleanStart=false</code> 重连后，Broker 会先跳过并清理已过期的消息，再按 <code>Receive Maximum</code> 窗口平滑补发积压消息，避免瞬间压垮客户端。</p>

<h3>数据目录备份与恢复</h3>
<p>备份或迁移单机节点的数据时，直接围绕 <code>jmqx.storage.rocksdb.path</code>（默认 <code>data/jmqx-rocksdb</code>）操作即可：</p>
<ol>
  <li><strong>先停机或挂载只读快照</strong>：停止 JMQX 进程（确保内存缓冲刷盘并释放目录锁），或在文件系统/云盘层创建一致性快照。</li>
  <li><strong>归档整个数据目录</strong>：完整拷贝目录内全部文件，不要只拷单个子文件。</li>
  <li><strong>确保单进程独占</strong>：恢复到新节点或容器时，每个节点必须挂载独立的数据目录或 PVC，不要让多个 JMQX 实例同时指向同一个目录。</li>
</ol>
<div class="code-block">
  <div class="code-head"><span>bash（停机后备份本地数据目录）</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 1. 优雅停止 JMQX 进程
# 2. 打包数据目录（以默认路径为例）
tar -czf jmqx-data-backup-$(date +%Y%m%d-%H%M%S).tar.gz -C data jmqx-rocksdb

# 3. 恢复时解压到目标节点的独立数据目录后启动
mkdir -p /opt/jmqx/data
tar -xzf jmqx-data-backup-20270101-000000.tar.gz -C /opt/jmqx/data
java -Djmqx.storage.rocksdb.path=/opt/jmqx/data/jmqx-rocksdb \\
     -Djmqx.storage.durability=balanced \\
     -jar jmqx-app/target/jmqx-app.jar</code></pre>
</div>
`
  }
];
