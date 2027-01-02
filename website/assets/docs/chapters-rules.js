export const RULES_CHAPTERS = [
  {
    id: "rule-engine",
    group: "数据集成与规则引擎",
    title: "SQL 规则引擎使用指南",
    breadcrumb: "数据集成与规则引擎 / SQL 规则引擎",
    lead: "使用熟悉的 SQL 语句（SELECT ... FROM ... WHERE ...）实时筛选 MQTT 消息、提取嵌套 JSON 字段并转换数据，再将结果推送到告警主题、Kafka、数据库或 HTTP Webhook。规则修改后无需重启节点即可热生效，并在集群各节点间自动同步。",
    source: "SQL 规则引擎 · /api/v2/rules · config/rules.yaml",
    html: `
<h2 id="re-syntax">SQL 语法结构</h2>
<p>每条规则由三部分组成：<code>SELECT</code> 指定要提取或转换的字段，<code>FROM</code> 指定要监听的 MQTT 主题过滤器（支持 <code>+</code> 和 <code>#</code> 通配符，需使用双引号包裹），可选的 <code>WHERE</code> 用于过滤满足条件的消息。</p>
<div class="code-block">
  <div class="code-head"><span>SQL</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>SELECT
  clientid,
  topic,
  payload.temp AS temp,
  upper(coalesce(payload.unit, 'c')) AS unit,
  concat('alert:', clientid) AS tag
FROM "sensors/+/data"
WHERE payload.temp &gt; 80 AND regex_match(topic, '^sensors/room')</code></pre>
</div>
<p>如需直接转发完整消息上下文，也可以使用 <code>SELECT * FROM "sensors/#"</code>。当 SQL 中未引用任何 <code>payload.*</code> 字段或 <code>*</code> 时，系统会跳过 JSON 解析，进一步降低消息处理开销。</p>

<h2 id="re-context">内置事件上下文字段</h2>
<p>编写 <code>SELECT</code> 与 <code>WHERE</code> 时，可直接引用以下消息字段；对于 JSON 消息体，支持通过点号访问嵌套对象和数组元素（例如 <code>payload.metrics.cpu</code> 或 <code>payload.readings.0</code>）。</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>字段名</th><th>类型</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>clientid</code></td><td>String</td><td>发布消息的客户端 ID</td></tr>
      <tr><td><code>username</code></td><td>String</td><td>发布消息的客户端用户名</td></tr>
      <tr><td><code>topic</code></td><td>String</td><td>实际发布主题名</td></tr>
      <tr><td><code>payload</code></td><td>JSON / String</td><td>消息载荷；引用 JSON 子字段或 <code>*</code> 时自动按 JSON 解析，否则保留原始字符串</td></tr>
      <tr><td><code>payload.a.b</code></td><td>Any</td><td>嵌套 JSON 字段或数组下标点号访问</td></tr>
      <tr><td><code>qos</code></td><td>Number</td><td>消息 QoS 等级（0 / 1 / 2）</td></tr>
      <tr><td><code>retain</code></td><td>Boolean</td><td>Retain 保留消息标记</td></tr>
      <tr><td><code>timestamp</code></td><td>Long</td><td>Broker 接收时间戳（毫秒）</td></tr>
      <tr><td><code>user_properties</code></td><td>Map</td><td>MQTT 5.0 <code>User Properties</code>（也可通过 <code>user_properties.key</code> 或 <code>headers.key</code> 读取单个键值）</td></tr>
    </tbody>
  </table>
</div>

<h2 id="re-functions">全部 10 个内置 SQL 函数</h2>
<p>内置函数可用于 <code>SELECT</code> 字段转换以及 <code>WHERE</code> 条件判断：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>函数签名</th><th>说明</th><th>示例</th></tr></thead>
    <tbody>
      <tr><td><code>upper(s)</code></td><td>转为大写</td><td><code>upper('ok')</code> → <code>"OK"</code></td></tr>
      <tr><td><code>lower(s)</code></td><td>转为小写</td><td><code>lower('HIGH')</code> → <code>"high"</code></td></tr>
      <tr><td><code>trim(s)</code></td><td>去除首尾空白字符</td><td><code>trim(' hi ')</code> → <code>"hi"</code></td></tr>
      <tr><td><code>strlen(s)</code></td><td>返回字符串长度</td><td><code>strlen(payload.sn) &gt;= 8</code></td></tr>
      <tr><td><code>coalesce(a, b, ...)</code></td><td>返回第一个非 null 的值</td><td><code>coalesce(payload.id, clientid)</code></td></tr>
      <tr><td><code>abs(n)</code></td><td>返回数值绝对值</td><td><code>abs(payload.offset) &gt; 3</code></td></tr>
      <tr><td><code>round(n)</code></td><td>四舍五入取整</td><td><code>round(payload.temp)</code></td></tr>
      <tr><td><code>concat(a, b, ...)</code></td><td>拼接多个参数为字符串</td><td><code>concat(clientid, ':', topic)</code></td></tr>
      <tr><td><code>regex_match(s, pattern)</code></td><td>正则表达式匹配</td><td><code>regex_match(topic, '^factory/')</code></td></tr>
      <tr><td><code>json_encode(obj)</code></td><td>将对象序列化为 JSON 字符串</td><td><code>json_encode(payload)</code></td></tr>
    </tbody>
  </table>
</div>

<h3>常见物联网规则示例</h3>
<p><strong>1. 设备高温告警与字段标准化</strong>：仅筛选 80 度以上的房间传感器数据，并补全默认单位。</p>
<div class="code-block">
  <div class="code-head"><span>SQL</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>SELECT
  clientid,
  topic,
  round(payload.temp) AS temp_c,
  upper(coalesce(payload.unit, 'c')) AS unit,
  timestamp
FROM "sensors/+/telemetry"
WHERE payload.temp &gt; 80 AND regex_match(topic, '^sensors/room-')</code></pre>
</div>
<p><strong>2. 低电量筛选与标识补全</strong>：设备未上报 <code>device_id</code> 时自动回退为 <code>clientid</code>，便于统一写入告警表。</p>
<div class="code-block">
  <div class="code-head"><span>SQL</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>SELECT
  coalesce(payload.device_id, clientid) AS device_id,
  payload.battery AS battery,
  json_encode(payload) AS raw_payload
FROM "devices/#"
WHERE payload.battery &lt; 20</code></pre>
</div>
<p><strong>3. 产线故障事件路由</strong>：校验序列号长度并统一转为小写状态码，方便推送至下游 Kafka 主题。</p>
<div class="code-block">
  <div class="code-head"><span>SQL</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>SELECT
  clientid,
  lower(trim(payload.status)) AS status,
  payload.error_code AS error_code,
  concat(clientid, ':', payload.error_code) AS event_key
FROM "factory/+/events"
WHERE strlen(payload.sn) &gt;= 8 AND lower(payload.status) = 'error'</code></pre>
</div>

<h2 id="re-lifecycle">规则管理、<code>rules.yaml</code> 与集群热同步</h2>
<p>JMQX 提供三种管理规则的方式，所有变更均<strong>无需重启服务</strong>，且会自动同步至集群内的所有节点：</p>
<ul>
  <li><strong>Web 控制台</strong>：在「SQL 规则引擎」页面可视化新建、编辑、启停和删除规则，并查看每条规则与 Sink 的运行计数。</li>
  <li><strong>REST API v2</strong>：通过 <code>GET /api/v2/rules</code>、<code>POST /api/v2/rules</code> 和 <code>DELETE /api/v2/rules/{id}</code> 接入 CI/CD 或运维平台。提交前会自动校验 SQL 语法；如果语法有误，接口会直接返回 HTTP <code>400</code>，不会创建无效规则。</li>
  <li><strong>声明式配置文件（<code>config/rules.yaml</code>）</strong>：适合将基础规则纳入版本控制。除类路径下的 <code>config/rules.yaml</code> 外，还可通过启动参数 <code>-Djmqx.rules.file=/path/to/rules.yaml</code> 指定外部文件。</li>
</ul>
<p><strong>生效优先级</strong>：通过 Web 控制台或 REST API 创建、修改并持久化的规则优先级最高。服务启动加载 <code>rules.yaml</code> 时，只会注册当前尚不存在的规则 ID，因此重启不会覆盖线上的热更新结果。</p>

<h3>通过 REST API 创建或更新规则</h3>
<div class="code-block">
  <div class="code-head"><span>Shell</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>curl -X POST http://127.0.0.1:18080/api/v2/rules \\
  -H "Content-Type: application/json" \\
  -d '{
    "id": "high_temp_alert",
    "sql": "SELECT clientid, topic, payload.temp AS temp FROM \\"sensors/+/data\\" WHERE payload.temp &gt; 80",
    "enabled": true,
    "sinks": [
      {
        "id": "s1",
        "type": "republish",
        "topic": "alerts/\${clientid}",
        "qos": 1,
        "retain": false
      }
    ]
  }'</code></pre>
</div>
<div class="code-block">
  <div class="code-head"><span>Shell</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 查询全部规则及投递指标
curl http://127.0.0.1:18080/api/v2/rules

# 删除指定规则（自动同步至全集群）
curl -X DELETE http://127.0.0.1:18080/api/v2/rules/high_temp_alert</code></pre>
</div>

<h3>通过 <code>config/rules.yaml</code> 声明规则</h3>
<div class="code-block">
  <div class="code-head"><span>config/rules.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  rules:
    enabled: true
    definitions:
      - id: high_temp_alert
        sql: SELECT clientid, topic, payload.temp AS temp FROM "sensors/+/data" WHERE payload.temp &gt; 80
        enabled: true
        sinks:
          - id: s1
            type: republish
            topic: alerts/\${clientid}
            qos: 1
            retain: false</code></pre>
</div>
`
  },
  {
    id: "data-sinks",
    group: "数据集成与规则引擎",
    title: "数据集成 Sink 与消息桥接",
    breadcrumb: "数据集成与规则引擎 / 数据集成 Sink 与消息桥接",
    lead: "规则匹配后的消息会被写入对应 Sink 的独立缓冲区，并由后台按批次异步发送。即使外部数据库、Kafka 或 HTTP Webhook 出现延迟或短暂故障，也不会拖慢或阻塞线上 MQTT 消息的正常收发。",
    source: "数据集成 Sink · /api/v2/rules · config/bridge.yaml",
    html: `
<h2 id="sink-arch">异步缓冲与批量投递机制</h2>
<p>每个规则 Sink 都彼此独立运行：一条规则可以同时绑定多个 Sink（例如同时写 Kafka 和 Webhook），其中某个目标变慢只会影响它自己的缓冲区，不会波及其他 Sink 或实时 MQTT 通信。</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>默认参数</th><th>默认值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>queueCapacity</code></td><td><code>8192</code></td><td>单个 Sink 的独立缓冲容量；队列满时直接丢弃新事件并计入 <code>dropped</code>，避免阻塞 MQTT 收发</td></tr>
      <tr><td><code>maxBatchSize</code></td><td><code>128</code></td><td>单次异步批量发送的最大记录数</td></tr>
      <tr><td><code>maxLingerMs</code></td><td><code>50 ms</code></td><td>攒批最长等待时间，达到批次大小或超时即刻发送</td></tr>
      <tr><td><code>maxRetries</code></td><td><code>2</code></td><td>发送失败后的退避重试次数（间隔 20ms、40ms 递增）；重试耗尽后计入 <code>deadLetter</code></td></tr>
    </tbody>
  </table>
</div>
<p>通过 <code>GET /api/v2/rules</code> 或 Web 控制台，可随时查看每个 Sink 的 <code>delivered</code>（成功投递数）、<code>dropped</code>（缓冲满丢弃数）与 <code>deadLetter</code>（重试耗尽失败数）指标，方便排查下游健康状况。</p>

<h2 id="sink-republish">1. Republish（重发布回 MQTT 主题）</h2>
<p>将规则处理后的结果重新发布到 Broker 内的另一个 MQTT 主题，适合做告警分发或主题格式归一化。目标主题支持 <code>\${topic}</code>、<code>\${clientid}</code>、<code>\${ruleid}</code> 以及任意 SQL <code>SELECT</code> 输出字段作为模板变量；系统内置防回环保护，避免重发布消息再次触发无限循环。</p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>{
  "id": "s_repub",
  "type": "republish",
  "topic": "alerts/\${clientid}",
  "qos": 1,
  "retain": false
}</code></pre>
</div>

<h2 id="sink-kafka">2. Kafka</h2>
<p>批量将规则输出以 JSON 字符串发送到指定 Kafka 主题。目标主题同样支持 <code>\${topic}</code>、<code>\${clientid}</code>、<code>\${ruleid}</code> 及输出字段模板；可通过 <code>keyField</code> 指定分区键（默认使用 <code>clientid</code>，确保同一设备的消息保持有序），每批发送后等待 Broker 确认（10 秒超时），失败自动重试。</p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>{
  "id": "s_kafka",
  "type": "kafka",
  "bootstrapServers": "127.0.0.1:9092",
  "topic": "iot-alerts-\${clientid}",
  "keyField": "clientid",
  "acks": "1",
  "compressionType": "lz4"
}</code></pre>
</div>
<p>常用配置项：<code>acks</code> 默认为 <code>"1"</code>（如需更高持久性可设为 <code>"all"</code>），<code>compressionType</code> 默认为 <code>"lz4"</code>，适合高吞吐物联网遥测场景。</p>

<h2 id="sink-jdbc">3. JDBC 批量入库（MySQL / PostgreSQL）</h2>
<p>使用数据库连接池以事务批处理方式执行自定义 <code>INSERT</code> 语句，写入失败时会自动回滚当前批次并按策略重试。<code>paramFields</code> 按顺序绑定 SQL 中的 <code>?</code> 占位符，除 <code>clientid</code>、<code>topic</code>、<code>ruleid</code> 与任意 SQL 输出字段外，还支持特殊变量 <code>_json</code>，用于将整条规则结果序列化为 JSON 字符串写入单列。</p>
<p><strong>MySQL 示例：</strong></p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>{
  "id": "s_mysql",
  "type": "jdbc",
  "jdbcUrl": "jdbc:mysql://127.0.0.1:3306/jmqx",
  "username": "root",
  "password": "",
  "sql": "INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)",
  "paramFields": ["clientid", "temp", "_json"],
  "maxPoolSize": 4
}</code></pre>
</div>
<p><strong>PostgreSQL 示例：</strong></p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>{
  "id": "s_pg",
  "type": "jdbc",
  "jdbcUrl": "jdbc:postgresql://127.0.0.1:5432/jmqx",
  "username": "postgres",
  "password": "your-password",
  "sql": "INSERT INTO mqtt_alerts(client_id, temp, raw_json) VALUES (?, ?, ?)",
  "paramFields": ["clientid", "temp", "_json"],
  "maxPoolSize": 4
}</code></pre>
</div>

<h2 id="sink-webhook">4. HTTP Webhook 与 5. Log</h2>
<p><strong>HTTP Webhook</strong> 通过复用连接池将每批匹配事件以 JSON 数组的形式异步 <code>POST</code> 至目标 URL，可自定义请求超时时间与认证请求头；若对方返回非 2xx 状态码或连接超时，会自动触发重试。</p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>{
  "id": "s_hook",
  "type": "webhook",
  "url": "http://127.0.0.1:9000/hook",
  "timeoutMs": 3000,
  "headers": {
    "Authorization": "Bearer your-token"
  }
}</code></pre>
</div>
<p><strong>Log Sink</strong>（<code>type: "log"</code>）会直接将匹配结果输出到服务日志，适合在上线前快速调试规则 SQL 和检查提取出的字段内容：</p>
<div class="code-block">
  <div class="code-head"><span>JSON</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>{
  "id": "s_log",
  "type": "log"
}</code></pre>
</div>

<h2 id="sink-spi">自定义 SPI 扩展（<code>jmqx-spi</code>）</h2>
<p>除了内置目标外，你可以通过零运行时依赖的 <code>jmqx-spi</code> 模块（<code>ServiceLoader</code> 自动发现）编写自定义 <code>BrokerLifecycleHook</code>、<code>MessageBridgePlugin</code> 与 <code>RuleSinkPlugin</code>。自定义规则 Sink 会自动接入异步微批队列与重试/死信指标。详见 <a href="https://github.com/lcwSeven/jmqx/blob/master/docs/SPI_GUIDE.md" target="_blank" rel="noreferrer noopener">SPI 扩展指南 ↗</a> 与可运行示例 <a href="https://github.com/lcwSeven/jmqx/tree/master/examples/spi-plugin-demo" target="_blank" rel="noreferrer noopener">examples/spi-plugin-demo ↗</a>。</p>

<h2 id="sink-vs-bridge">规则引擎 Sink 与传统 Message Bridge 对比</h2>
<p>新建数据集成任务时，建议优先使用 SQL 规则引擎 Sink：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>对比项</th><th>SQL 规则引擎 Sink（推荐）</th><th>传统 Bridge（<code>config/bridge.yaml</code>）</th></tr></thead>
    <tbody>
      <tr><td>过滤与转换</td><td>支持完整 <code>SELECT / WHERE</code> 与 10 个内置 SQL 函数</td><td>仅支持主题过滤（原样透传）</td></tr>
      <tr><td>热更新与集群同步</td><td>Web 控制台 / REST API v2 热发布，自动同步至全集群</td><td>通过管理控制台配置同步</td></tr>
      <tr><td>支持目标</td><td><code>republish / kafka / jdbc / webhook / log</code></td><td><code>kafka / rocketmq / mysql</code></td></tr>
      <tr><td>故障隔离与指标</td><td>独立缓冲与批量重试，提供 <code>delivered / dropped / deadLetter</code> 计数</td><td>共享全局异步发送队列</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
