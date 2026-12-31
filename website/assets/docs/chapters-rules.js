export const RULES_CHAPTERS = [
  {
    id: "rule-engine",
    group: "数据集成与规则引擎",
    title: "SQL 规则引擎完全指南",
    breadcrumb: "数据集成与规则引擎 / SQL Rule Engine",
    lead: "独立模块 jmqx-rule 实现了 EMQX 风格的 SQL 规则引擎：递归下降编译为无反射 AST，热路径通过不可变索引快照无锁匹配，并通过 Multi-Raft admin.rules 全集群热同步、持久化于 cf_admin。",
    source: "jmqx-rule/src/main/java/com/jmqx/rule/RuleEngine.java",
    html: `
<h2 id="re-syntax">SQL 语法结构</h2>
<p>每条规则由 <code>SELECT</code> 投影、<code>FROM</code> 主题过滤器与可选 <code>WHERE</code> 过滤条件组成：</p>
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

<h2 id="re-context">内置事件上下文字段</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>字段名</th><th>类型</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>clientid</code></td><td>String</td><td>发布消息的客户端 ID</td></tr>
      <tr><td><code>username</code></td><td>String</td><td>发布消息的客户端用户名</td></tr>
      <tr><td><code>topic</code></td><td>String</td><td>实际发布主题名</td></tr>
      <tr><td><code>payload</code></td><td>JSON / String</td><td>消息载荷（惰性 Jackson 解析，无 JSON 字段引用时不反序列化）</td></tr>
      <tr><td><code>payload.a.b</code></td><td>Any</td><td>嵌套 JSON 字段点号访问</td></tr>
      <tr><td><code>qos</code></td><td>Number</td><td>消息 QoS（0 / 1 / 2）</td></tr>
      <tr><td><code>retain</code></td><td>Boolean</td><td>Retain 标记位</td></tr>
      <tr><td><code>timestamp</code></td><td>Long</td><td>Broker 接收时间戳（毫秒）</td></tr>
      <tr><td><code>user_properties</code></td><td>Map</td><td>MQTT 5.0 <code>User Properties</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="re-functions">全部 10 个内置 SQL 函数</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>函数签名</th><th>说明</th><th>示例</th></tr></thead>
    <tbody>
      <tr><td><code>upper(s)</code></td><td>转大写</td><td><code>upper('ok')</code> → <code>"OK"</code></td></tr>
      <tr><td><code>lower(s)</code></td><td>转小写</td><td><code>lower('HIGH')</code> → <code>"high"</code></td></tr>
      <tr><td><code>trim(s)</code></td><td>去除首尾空白</td><td><code>trim(' hi ')</code> → <code>"hi"</code></td></tr>
      <tr><td><code>strlen(s)</code></td><td>字符串长度</td><td><code>strlen(payload.sn) &gt;= 8</code></td></tr>
      <tr><td><code>coalesce(a, b, ...)</code></td><td>返回首个非 null 值</td><td><code>coalesce(payload.id, clientid)</code></td></tr>
      <tr><td><code>abs(n)</code></td><td>数值绝对值</td><td><code>abs(payload.offset) &gt; 3</code></td></tr>
      <tr><td><code>round(n)</code></td><td>四舍五入取整</td><td><code>round(payload.temp)</code></td></tr>
      <tr><td><code>concat(a, b, ...)</code></td><td>多参数拼接字符串</td><td><code>concat(clientid, ':', topic)</code></td></tr>
      <tr><td><code>regex_match(s, pattern)</code></td><td>正则表达式匹配</td><td><code>regex_match(topic, '^factory/')</code></td></tr>
      <tr><td><code>json_encode(obj)</code></td><td>序列化对象为 JSON 字符串</td><td><code>json_encode(payload)</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="re-lifecycle">声明式 <code>rules.yaml</code> 与集群热同步优先级</h2>
<p>JMQX 支持两种规则下发方式，按以下优先级协同工作：</p>
<ol>
  <li><strong>RocksDB 持久化规则（<code>cf_admin</code>，优先级最高）</strong>：通过 <code>POST /api/v2/rules</code> 或控制台「SQL 规则引擎」页创建/修改的规则会先执行 <code>RuleSqlParser.parse(sql)</code> 校验（非法 SQL 直接返回 HTTP <code>400</code>，<strong>绝不</strong>分配孤儿 Sink 线程），再经 Multi-Raft <code>admin.rules</code> 命名空间复制到全集群并写入 <code>cf_admin</code>。</li>
  <li><strong>声明式 <code>config/rules.yaml</code> 与 <code>-Djmqx.rules.file</code></strong>：启动时通过 <code>DeclarativeRuleLoader</code> 加载；仅注册 <code>cf_admin</code> 中尚未存在的规则 ID，避免重启覆盖线上热更新。</li>
</ol>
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
    breadcrumb: "数据集成与规则引擎 / Sinks & Bridge",
    lead: "每个规则 Sink 均继承 AbstractBatchedRuleSink，拥有独立的有界阻塞队列与虚拟线程微批消费者，确保慢速下游绝不会反压或阻塞 MQTT 消息转发主路径。",
    source: "jmqx-rule/src/main/java/com/jmqx/rule/sink/AbstractBatchedRuleSink.java",
    html: `
<h2 id="sink-arch">隔离微批 Sink 执行模型</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>默认参数</th><th>数值</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td><code>queueCapacity</code></td><td><code>8192</code></td><td>单 Sink 独立有界队列，满队列非阻塞丢弃并计入 <code>dropped</code></td></tr>
      <tr><td><code>maxBatchSize</code></td><td><code>128</code></td><td>单次 <code>writeBatch</code> 最大攒批条数</td></tr>
      <tr><td><code>maxLingerMs</code></td><td><code>50 ms</code></td><td>最大等待攒批窗口</td></tr>
      <tr><td><code>maxRetries</code></td><td><code>2</code></td><td>指数退避重试次数（20ms, 40ms...），耗尽后计入 <code>deadLetter</code></td></tr>
    </tbody>
  </table>
</div>

<h2 id="sink-republish">1. Republish（重发布回 Broker）</h2>
<p>支持 <code>\${topic}</code>、<code>\${clientid}</code>、<code>\${ruleid}</code> 及任意 SQL 输出字段模板。内部通过特殊源标识 <code>$rule</code> 防止无限回环。</p>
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

<h2 id="sink-kafka">2. Kafka（<code>KafkaBatchedRuleSink</code>）</h2>
<p>底层采用 <code>KafkaProducer&lt;String, String&gt;</code>（默认 <code>linger.ms=10</code>、<code>batch.size=65536</code>、<code>lz4</code> 压缩），每批执行 <code>flush()</code> 并等待 Broker 确认（10s 超时），失败自动触发退避重试。</p>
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

<h2 id="sink-jdbc">3. JDBC 批量入库（<code>JdbcBatchedRuleSink</code>）</h2>
<p>基于 HikariCP 连接池与 <code>PreparedStatement.addBatch() / executeBatch()</code> 事务批处理，失败自动回滚并重试。特殊参数名 <code>_json</code> 会将整条规则投影结果序列化为 JSON 字符串绑定。</p>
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

<h2 id="sink-webhook">4. Webhook &amp; 5. Log</h2>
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
<p><code>type: "log"</code> 会将匹配后的事件直接写入日志，适合规则联调测试。</p>

<h2 id="sink-vs-bridge">规则引擎 Sink vs 传统 Message Bridge</h2>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>对比项</th><th>SQL 规则引擎 Sink（推荐）</th><th>传统 Bridge（<code>config/bridge.yaml</code>）</th></tr></thead>
    <tbody>
      <tr><td>过滤与转换</td><td>完整 <code>SELECT / WHERE</code> + 10 个 SQL 函数</td><td>仅主题过滤器（原样透传）</td></tr>
      <tr><td>热更新</td><td>REST API v2 / 控制台热发布 + Multi-Raft 同步</td><td>管理控制台配置同步</td></tr>
      <tr><td>目标支持</td><td><code>republish / kafka / jdbc / webhook / log</code></td><td><code>kafka / rocketmq / mysql</code></td></tr>
      <tr><td>隔离与指标</td><td>独立微批队列、<code>delivered / dropped / deadLetter</code></td><td>全局异步 worker 队列</td></tr>
    </tbody>
  </table>
</div>
`
  }
];
