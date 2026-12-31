export const PROTOCOL_CHAPTERS = [
  {
    id: "features",
    group: "MQTT 协议与核心能力",
    title: "MQTT 3.1.1 & 5.0 协议特性",
    breadcrumb: "MQTT 协议与核心能力 / Protocol Features",
    lead: "JMQX v2.2 完整兼容 MQTT 3.1.1 并深度对齐 MQTT 5.0 核心规范，覆盖会话管理、流控背压、主题别名、订阅选项、属性透传与优雅断开。",
    source: "jmqx-core/src/main/java/com/jmqx/broker/core/MqttBrokerMessageHandler.java",
    html: `
<h2 id="mqtt-matrix">协议能力矩阵</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>特性</th><th>MQTT 3.1.1</th><th>MQTT 5.0</th><th>JMQX 实现细节</th></tr></thead>
    <tbody>
      <tr><td>QoS 0 / 1 / 2</td><td>✓</td><td>✓</td><td>由 <code>jmqx.broker.maxQos</code> 控制上限；QoS 1/2 持久化至 <code>cf_qos1</code> / <code>cf_qos2</code></td></tr>
      <tr><td>Clean Start / Session Expiry</td><td>Clean Session</td><td>✓</td><td>支持 <code>0</code>（立即清理）、有限秒数（时间轮到期）与 <code>0xFFFFFFFF</code>（永不过期）</td></tr>
      <tr><td>Server-Assigned ClientId</td><td>—</td><td>✓</td><td>空 <code>clientId</code> 连接自动生成唯一 ID 并通过 <code>ASSIGNED_CLIENT_IDENTIFIER</code> 回传</td></tr>
      <tr><td>动态 KeepAlive</td><td>✓</td><td>✓</td><td>按 <code>ceil(keepAlive * 1.5)</code> 秒动态替换通道 <code>IdleStateHandler</code></td></tr>
      <tr><td>Topic Alias</td><td>—</td><td>✓</td><td>每连接独立 <code>TopicAliasTable</code>（默认上限 64）；越界或未绑定主动断开</td></tr>
      <tr><td>Receive Maximum</td><td>—</td><td>✓</td><td>按连接追踪出站 QoS 1/2 在途数，超限报文自动进入有界 <code>MQueue</code>，ACK 释放槽位后排空</td></tr>
      <tr><td>Maximum Packet Size</td><td>—</td><td>✓</td><td>出站自动跳过超过客户端声明上限的报文</td></tr>
      <tr><td>Will Delay Interval</td><td>—</td><td>✓</td><td>实际延迟取 <code>min(willDelay, sessionExpiry)</code>，由 <code>HashedWheelTimer</code> 调度</td></tr>
      <tr><td>Message Expiry Interval</td><td>—</td><td>✓</td><td>支持 <code>PUBLICATION_EXPIRY_INTERVAL</code>，离线/Retained/MQueue 读取时懒清理过期消息</td></tr>
      <tr><td>订阅选项（NL/RAP/RH/SubId）</td><td>—</td><td>✓</td><td>支持 <code>No Local</code>、<code>Retain As Published</code>、<code>Retain Handling 0/1/2</code>、<code>Subscription Identifier</code></td></tr>
      <tr><td>属性透传</td><td>—</td><td>✓</td><td>透传 <code>User Properties</code>、<code>Payload Format Indicator</code>、<code>Content Type</code>、<code>Response Topic</code>、<code>Correlation Data</code></td></tr>
      <tr><td>DISCONNECT Reason Code</td><td>断开不发遗嘱</td><td>✓</td><td><code>0x04</code> 断开时仍发布遗嘱；节点排水主动下发 <code>0x8B</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="mqtt-will">遗嘱消息（Will Message）与延迟触发</h2>
<p>当 <code>jmqx.will.persist.enabled=true</code>（默认）时，遗嘱消息持久化在统一 RocksDB 的 <code>cf_will</code> 列族中（v2 二进制格式包含 <code>willDelayIntervalSeconds</code> 与 <code>messageExpiryIntervalSeconds</code>）。</p>
<ul>
  <li><strong>正常断开</strong>：MQTT 3.1.1 发送 <code>DISCONNECT</code> 或 MQTT 5.0 发送 <code>0x00</code> 时不发布遗嘱并清理记录。</li>
  <li><strong>异常断开或 <code>DISCONNECT(0x04)</code></strong>：若存在遗嘱，按 <code>effectiveWillDelay = min(willDelay, sessionExpiry)</code> 提交给 <code>BrokerTimerWheel</code>；若客户端在延迟窗口内重连，则立即取消定时器不发送遗嘱。</li>
  <li><strong>防超大载荷攻击</strong>：超过 <code>jmqx.broker.maxWillPayloadBytes</code>（默认 <code>1 MB</code>）的遗嘱会在 <code>CONNECT</code> 阶段直接拒绝。</li>
</ul>

<h2 id="mqtt-subopts">MQTT 5.0 订阅选项语义</h2>
<ul>
  <li><strong><code>No Local (NL=1)</code></strong>：若消息发布者与订阅者为同一 <code>clientId</code>，则跳过回投。</li>
  <li><strong><code>Retain As Published (RAP=1)</code></strong>：转发消息时保留原发布报文的 <code>retain</code> 标记位；为 <code>0</code> 时正常转发强制置 <code>false</code>。</li>
  <li><strong><code>Retain Handling (RH)</code></strong>：<code>0</code> = 每次 SUBSCRIBE 都下发匹配 Retained；<code>1</code> = 仅在订阅不存在时下发；<code>2</code> = 从不下发。</li>
  <li><strong><code>Subscription Identifier</code></strong>：与订阅绑定存储（并持久化于 <code>cf_session</code>），出站投递时自动写回 MQTT 5.0 属性。</li>
</ul>

<div class="callout note">
  <strong class="callout-title">防旧连接误清理保护</strong>
  <p>当同 <code>clientId</code> 发生重连踢旧时，<code>onDisconnect</code> 严格校验 <code>session.channel() == channel</code>，避免延迟到达的旧 TCP 断开回调误删新连接的在线会话与订阅状态。</p>
</div>
`
  },
  {
    id: "routing-shared",
    group: "MQTT 协议与核心能力",
    title: "双层路由、共享订阅与保留消息",
    breadcrumb: "MQTT 协议与核心能力 / Routing & Retained",
    lead: "深入解析 JMQX v2 如何通过双层路由索引、无锁共享订阅快照、预编码 QoS 0 线帧与前缀索引 Retained 存储实现高吞吐低延迟消息扇出。",
    source: "jmqx-core/src/main/java/com/jmqx/broker/core/PublishRouter.java",
    html: `
<h2 id="route-two-tier">双层本地订阅路由（LocalSubscriptionRegistry）</h2>
<p>过去使用单一大 Trie 且每节点预分配 5 个 <code>ConcurrentHashMap</code>，配合正则 <code>String.split("/")</code>，在海量唯一设备主题场景下造成严重的堆膨胀与 GC 压力。v2 重构为双层结构：</p>
<ul>
  <li><strong>Tier 1 — 精确主题 O(1) 哈希表</strong>：不含 <code>+</code> / <code>#</code> 的主题直接通过 <code>ConcurrentHashMap</code> 精确查表；单订阅者时直接存储单对象引用，<strong>零 <code>Set</code> 分配</strong>。</li>
  <li><strong>Tier 2 — 懒初始化无正则通配符 Trie</strong>：仅当主题过滤器包含通配符时才插入 Trie；节点子节点映射按需懒创建，使用零分配 <code>TopicMatcher</code> 基于 <code>indexOf('/')</code> 扫描层级。</li>
</ul>

<h2 id="route-zerocopy">零拷贝路由与 QoS 0 预编码广播</h2>
<p><code>PublishRouter</code> 针对一对多高扇出场景做了两级内存优化：</p>
<ol>
  <li><strong><code>RoutablePayload</code> 引用计数直通</strong>：入站 <code>PUBLISH</code> 通过 <code>ByteBuf.retainedSlice()</code> 封装，不再立即拷贝成堆 <code>byte[]</code>；仅在落盘或跨节点转发等真正需要字节数组时按需物化。</li>
  <li><strong><code>MqttPublishFrameEncoder</code> 预编码线帧</strong>：QoS 0 扇出且无每订阅者差异化属性时，按协议版本（MQTT 3.1.1 / 5.0）分别只编码 <strong>1 次</strong>完整线帧，所有目标 Channel 共享 <code>retainedDuplicate()</code> 直接写出。</li>
</ol>

<h2 id="route-shared">无锁共享订阅（<code>$share/{group}/{topicFilter}</code>）</h2>
<p><code>SharedSubscriptionManager</code> 在写侧更新成员时原子替换不可变 <code>volatile String[]</code> 快照数组；消息热路径轮询选取消费者时 <strong>零加锁、零 <code>ArrayList</code> 拷贝</strong>。</p>
<ul>
  <li><strong>每组容量保护</strong>：由 <code>jmqx.shared.maxSubscribersPerGroup</code>（默认 <code>1000</code>）限制。</li>
  <li><strong>慢消费者剔除</strong>：当选中订阅者连续不可写（<code>!channel.isWritable()</code>）次数达到 <code>jmqx.shared.slowConsumerStrikeThreshold</code>（默认 <code>3</code>），自动从调度快照剔除，防止拖垮整组吞吐。</li>
  <li><strong>单遍全局路由</strong>：<code>DefaultGlobalSubscriptionRegistry</code> 在集群路由表中使用双层精确 + 共享感知通配符 Trie（<code>StampedLock</code> 读乐观锁），单次遍历返回全部远端普通节点与共享组候选节点，彻底消除旧版 O(G) 遍历。</li>
</ul>

<h2 id="route-retained">Retained 保留消息与前缀索引</h2>
<p><code>RocksDbRetainedMessageStore</code> 在内存中维护 <code>RetainedTopicIndex</code>（<code>StampedLock</code> 保护的轻量 Trie），通配符订阅时直接按前缀定位匹配主题并逐键读取，彻底消除旧版 <code>seekToFirst()</code> 全表扫描。</p>
<ul>
  <li><strong>TTL 过期</strong>：支持 MQTT 5.0 <code>PUBLICATION_EXPIRY_INTERVAL</code>，读取时懒检查并删除过期键。</li>
  <li><strong>内存与载荷保护</strong>：通过 <code>maxEntries</code>（100,000）、<code>maxBytes</code>（256 MB）、<code>maxPayloadBytes</code>（1 MB）与 <code>overflowStrategy</code>（<code>evict_lru</code> / <code>reject_new</code>）防止打满内存。</li>
</ul>
`
  },
  {
    id: "storage-session",
    group: "MQTT 协议与核心能力",
    title: "统一 9 列族 RocksDB 与会话持久化",
    breadcrumb: "MQTT 协议与核心能力 / Storage & Session",
    lead: "UnifiedRocksDbEngine 将过去分散的 5+ 个独立 RocksDB 实例收敛为单实例 9 列族，共享 Block Cache、Write Buffer Manager 与 Bloom Filter，同时完成离线 MQueue 与会话订阅快照的重启级持久化。",
    source: "jmqx-core/src/main/java/com/jmqx/store/rocksdb/UnifiedRocksDbEngine.java",
    html: `
<h2 id="st-unified">单实例架构与资源共享</h2>
<ul>
  <li><strong>默认路径</strong>：<code>data/jmqx-rocksdb</code>（通过 <code>jmqx.storage.rocksdb.path</code> 配置）</li>
  <li><strong>共享 64 MB <code>LRUCache</code></strong>：热数据块与索引/过滤器块统一 LRU 淘汰（<code>pinL0FilterAndIndexBlocksInCache=true</code>）。</li>
  <li><strong>共享 64 MB <code>WriteBufferManager</code></strong>：全局限制全部 9 个列族的 MemTable 总内存，避免 OOM。</li>
  <li><strong>10-bit <code>BloomFilter</code> + LZ4 压缩</strong>：显著降低点查放大与磁盘占用。</li>
  <li><strong>安全关闭顺序</strong>：JNI 层严格按 <code>CF Handles → DB → WriteOptions → Options → WriteBufferManager → Filter → Cache</code> 逆序释放。</li>
</ul>

<h2 id="st-cfs">9 列族完整职责表</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>列族名</th><th>对应组件</th><th>Key 格式 / 说明</th></tr></thead>
    <tbody>
      <tr><td><code>default</code></td><td>RocksDB 默认</td><td>系统保留列族</td></tr>
      <tr><td><code>cf_retained</code></td><td><code>RocksDbRetainedMessageStore</code></td><td><code>topic</code> → v1/v2 记录（含 <code>expireAtMs</code>）</td></tr>
      <tr><td><code>cf_qos1</code></td><td><code>RocksDbQos1InflightStore</code></td><td>QoS 1 出站在途报文，启动支持 key-only 恢复 <code>maxPacketId</code></td></tr>
      <tr><td><code>cf_qos2</code></td><td><code>RocksDbQos2InflightStore</code></td><td>QoS 2 入站/出站在途状态机</td></tr>
      <tr><td><code>cf_will</code></td><td><code>RocksDbWillMessageStore</code></td><td><code>clientId</code> → v1/v2 遗嘱（含 <code>willDelay</code> 与 <code>messageExpiry</code>）</td></tr>
      <tr><td><code>cf_mqueue</code></td><td><code>RocksDbOfflineMQueueStore</code></td><td><code>UTF-8(clientId) + 0x00 + 8-byte seq</code>，前缀有序扫描</td></tr>
      <tr><td><code>cf_session</code></td><td><code>RocksDbPersistentSessionStore</code></td><td><code>UTF-8(clientId)</code> → 完整 MQTT 5.0 <code>SubscriptionOptions</code> 列表</td></tr>
      <tr><td><code>cf_admin</code></td><td><code>RocksDbRuleStore</code></td><td><code>rule:&lt;ruleId&gt;</code> → 规则定义原始 JSON，重启自动恢复</td></tr>
      <tr><td><code>cf_builtin_auth</code></td><td><code>UnifiedBuiltInUserStore</code></td><td><code>principal</code> → 加密凭据，常驻句柄 + 内存 read-through 缓存</td></tr>
    </tbody>
  </table>
</div>

<h2 id="st-durability">三档耐久性模式（<code>jmqx.storage.durability</code>）</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>模式</th><th>WAL / fsync</th><th>离线 MQueue &amp; Session 落盘</th><th>适用场景</th></tr></thead>
    <tbody>
      <tr><td><code>strict</code></td><td>每次写入强制 fsync</td><td>启用</td><td>金融、政企强持久一致性场景</td></tr>
      <tr><td><code>balanced</code>（默认）</td><td>写 WAL，异步刷盘</td><td>启用</td><td>绝大多数生产 Core 节点</td></tr>
      <tr><td><code>memory_first</code></td><td>跳过非关键落盘</td><td>关闭（纯内存）</td><td>无状态 Replicant 接入节点、极限吞吐压测</td></tr>
    </tbody>
  </table>
</div>

<h2 id="st-mqueue">离线消息队列（<code>MQueue</code>）与重启恢复</h2>
<p>每个会话维护一个有界 <code>OfflineMessageQueue</code>（默认容量 <code>1000</code>），支持三种溢出策略：<code>DROP_OLDEST</code>（默认，同时异步删除 RocksDB 中的被淘汰记录）、<code>DROP_NEWEST</code>、<code>DISCONNECT</code>。</p>
<p>当客户端以 <code>cleanStart=false</code> 重连时（即使 Broker 刚经历重启）：</p>
<ol>
  <li><code>RocksDbPersistentSessionStore.load(clientId)</code> 恢复订阅关系及完整 MQTT 5.0 选项（若已过 <code>expireAtMs</code> 则懒删除并返回空）。</li>
  <li><code>CONNACK</code> 置位 <code>sessionPresent=true</code>。</li>
  <li><code>RocksDbOfflineMQueueStore.loadAll(clientId)</code> 按序加载所有未过期离线消息，跳过并批量清理已过期记录。</li>
  <li>客户端在 <code>Receive Maximum</code> 窗口允许范围内平滑接收积压消息，逐条从 <code>cf_mqueue</code> 删除。</li>
</ol>
<p>当客户端以 <code>cleanStart=true</code> 重连或会话过期间隔归零时，自动清理 <code>cf_session</code> 与 <code>cf_mqueue</code> 中该客户端的全部记录（互不影响其他客户端）。</p>
`
  }
];
