export const SECURITY_CHAPTERS = [
  {
    id: "authn",
    group: "安全与访问控制",
    title: "连接认证（Authentication）",
    breadcrumb: "安全与访问控制 / Authentication",
    lead: "JMQX 提供责任链式、零切换快路径、虚拟线程舱壁隔离与 Caffeine 有界缓存的连接认证管线，支持内置数据库、Redis、MySQL、PostgreSQL 与 HTTP 外部认证。",
    source: "jmqx-app/src/main/resources/config/security-auth.yaml",
    html: `
<h2 id="auth-pipeline">认证执行流程与性能设计</h2>
<ol>
  <li><strong>黑名单拦截</strong>：在认证前优先检查 <code>ClientBlacklist</code>（按 <code>clientId</code> 或客户端 IP 立即拒绝）。</li>
  <li><strong>快路径（<code>tryAuthenticateFast</code>）</strong>：命中 Caffeine 缓存（默认上限 <code>200,000</code> 条，TTL <code>jmqx.auth.cacheMillis</code> 默认 <code>60000ms</code>）或 <code>allow_all</code> / 常驻句柄内置数据库时，直接在 Netty EventLoop 返回结果，<strong>零线程切换</strong>。</li>
  <li><strong>虚拟线程舱壁（<code>VirtualThreadBulkheadExecutor</code>）</strong>：缓存未命中时异步提交至独立虚拟线程舱壁（默认最大并发 <code>256</code>），慢速外部 DB / HTTP 绝不会阻塞 IO 线程。</li>
  <li><strong>责任链顺序</strong>：按 <code>jmqx.auth.chain</code>（逗号分隔）依次评估，留空表示未配置认证器（默认放行）。</li>
</ol>

<h2 id="auth-builtin">内置数据库（<code>built_in_database</code>）</h2>
<p>数据存储于统一 RocksDB 的 <code>cf_builtin_auth</code> 列族，常驻句柄 + read-through 缓存，可通过 Vue 3 管理控制台手动新增或批量导入用户。</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  auth:
    chain: built_in_database
    cacheMillis: 60000
    builtInDatabase:
      accountType: username          # username 或 clientId
      passwordHashAlgorithm: sha256  # sha256 / md5 / bcrypt 等
      saltPosition: suffix           # prefix / suffix</code></pre>
</div>

<h2 id="auth-redis">Redis 认证（Lettuce 多路复用长连接）</h2>
<p><code>RedisAuthProvider</code> 复用单个 <code>LettuceRedisClient</code> TCP 长连接（异步 <code>getAsync</code>），按键规则 <code>{keyPrefix}:{username}</code> 读取期望密码进行校验：</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  auth:
    chain: redis
    redis:
      host: 127.0.0.1
      port: 6379
      password: ""
      db: 0
      keyPrefix: jmqx:auth
      timeoutMs: 2000

# Redis 数据示例：
# SET jmqx:auth:device-01 "secret-pass"</code></pre>
</div>

<h2 id="auth-db">MySQL / PostgreSQL 认证（HikariCP 连接池）</h2>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  auth:
    chain: mysql   # 或 postgresql
    mysql:
      url: jdbc:mysql://127.0.0.1:3306/jmqx
      user: root
      password: ""
      query: "SELECT password FROM mqtt_user WHERE username = ?"
      pool:
        minIdle: 1
        maxSize: 8
        connectionTimeoutMs: 3000
        idleTimeoutMs: 60000
        maxLifetimeMs: 600000</code></pre>
</div>

<h2 id="auth-http">HTTP 外部认证与组合链</h2>
<p>支持自定义 HTTP 方法、请求头、JSON 模板变量（<code>\${username}</code>、<code>\${password}</code>）、TLS、连接池与限流：</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  auth:
    # 推荐按“命中率高、延迟低 → 低命中外部源”排序
    chain: built_in_database,redis,http
    http:
      method: POST
      url: http://127.0.0.1:8080/auth/check
      headers: "content-type: application/json"
      tlsEnabled: false
      bodyTemplate: |
        {
          "username": "\${username}",
          "password": "\${password}"
        }
      poolSize: 4
      rateLimitPerSecond: 0
      requestTimeoutMs: 2000
      connectTimeoutMs: 1500
      pipelineCount: 2</code></pre>
</div>
`
  },
  {
    id: "authz",
    group: "安全与访问控制",
    title: "发布订阅授权（ACL）与黑名单",
    breadcrumb: "安全与访问控制 / Authorization (ACL)",
    lead: "控制每个客户端允许或拒绝执行哪些主题的 PUBLISH / SUBSCRIBE 操作，支持本地文件、Redis 单次 MGET 与 HTTP 回调，并配合 Caffeine 500k 缓存与虚拟线程舱壁保障热路径延迟。",
    source: "jmqx-plugin/src/main/java/com/jmqx/acl/RedisAclAuthorizer.java",
    html: `
<h2 id="acl-pipeline">ACL 评估机制</h2>
<ul>
  <li><strong>责任链与兜底</strong>：按 <code>jmqx.acl.chain</code> 顺序评估，返回 <code>ALLOW</code> / <code>DENY</code> 即终止；若全部返回 <code>NOT_FOUND</code>，则采用 <code>jmqx.acl.defaultAllow</code>（默认 <code>false</code>，遵循最小权限原则）。</li>
  <li><strong>Superuser 短路</strong>：由内置数据库或管理员登录标记为 <code>superuser=true</code> 的会话直接放行 ACL。</li>
  <li><strong>缓存与并发隔离</strong>：<code>CachedAclAuthorizer</code> 默认上限 <code>500,000</code> 条；未命中时隔离至并发上限 <code>512</code> 的虚拟线程舱壁，并按通道 <code>ChannelTaskSequencer</code> 严格保持发布顺序。</li>
</ul>

<h2 id="acl-file">本地规则文件（<code>file</code>）</h2>
<p><code>FileAclAuthorizer</code> 零外部依赖，直接实现了 <code>tryAuthorizeFast</code> 快路径。每行格式为 <code>&lt;allow|deny&gt; &lt;publish|subscribe|all&gt; &lt;username|*&gt; &lt;topicFilter&gt;</code>，支持 <code>#</code> 注释与主题通配符 <code>+</code> / <code>#</code>：</p>
<div class="code-block">
  <div class="code-head"><span>acl-rules.txt</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code># 允许设备上报自身遥测数据
allow publish device-01 sensors/device-01/#
# 允许业务服务订阅全部传感器
allow subscribe backend sensors/+/data
# 禁止普通用户发布到系统主题
deny publish * $SYS/#
# 允许其余订阅
allow subscribe * public/#</code></pre>
</div>

<h2 id="acl-redis">Redis ACL（6 候选键单次 <code>MGET</code>）</h2>
<p>v2 将旧版最多 6 次串行 Socket 请求合并为 <strong>单条 Lettuce 长连接上的 1 次 <code>MGET</code></strong>，并按从精确到通配的固定优先级匹配（值支持 <code>allow/true/1</code> 或 <code>deny/false/0</code>）：</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>优先级</th><th>Redis Key 模式</th><th>说明</th></tr></thead>
    <tbody>
      <tr><td>1</td><td><code>{prefix}:{action}:{username}:{topic}</code></td><td>最精确：特定动作 + 用户 + 主题</td></tr>
      <tr><td>2</td><td><code>{prefix}:{action}:{username}:*</code></td><td>特定动作 + 用户 + 全部主题</td></tr>
      <tr><td>3</td><td><code>{prefix}:{action}:*:{topic}</code></td><td>特定动作 + 全部用户 + 特定主题</td></tr>
      <tr><td>4</td><td><code>{prefix}:{action}:*:*</code></td><td>特定动作全局规则</td></tr>
      <tr><td>5</td><td><code>{prefix}:*:{username}:{topic}</code></td><td>全部动作 + 用户 + 主题</td></tr>
      <tr><td>6</td><td><code>{prefix}:*:*:*</code></td><td>全局兜底规则</td></tr>
    </tbody>
  </table>
</div>
<div class="code-block">
  <div class="code-head"><span>bash (Redis CLI 示例)</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>SET jmqx:acl:publish:device-01:sensors/room1/data allow
SET jmqx:acl:subscribe:device-01:* deny</code></pre>
</div>

<h2 id="acl-http">HTTP ACL 配置</h2>
<div class="code-block">
  <div class="code-head"><span>config/security-acl.yaml</span><button type="button" class="copy-btn" data-copy>复制</button></div>
  <pre><code>jmqx:
  acl:
    chain: file,redis,http
    defaultAllow: false
    cacheMillis: 60000
    http:
      url: http://127.0.0.1:8080/acl/check
      timeoutMs: 2000
      bodyTemplate: |
        {
          "clientId": "\${clientId}",
          "username": "\${username}",
          "topic": "\${topic}",
          "action": "\${action}"
        }</code></pre>
</div>

<h2 id="acl-blacklist">黑名单与集群即时阻断</h2>
<p>在管理控制台「黑名单」页或对应接口中按 <code>clientId</code> 或客户端 IP 添加黑名单后，变更通过 Raft 命名空间 <code>admin.security.blacklist</code> 同步到全集群节点，新连接立即被拒，存量连接可配合踢出接口即时断开。</p>
`
  }
];
