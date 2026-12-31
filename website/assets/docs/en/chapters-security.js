export const SECURITY_CHAPTERS = [
  {
    id: "authn",
    group: "Security & Access Control",
    title: "Authentication",
    breadcrumb: "Security & Access Control / Authentication",
    lead: "JMQX provides a chain-of-responsibility authentication pipeline featuring a zero-hop fast path, virtual-thread bulkhead isolation, and bounded Caffeine caching. It supports the built-in database, Redis, MySQL, PostgreSQL, and external HTTP backends.",
    source: "jmqx-app/src/main/resources/config/security-auth.yaml",
    html: `
<h2 id="auth-pipeline">Execution Flow & Performance Design</h2>
<ol>
  <li><strong>Blacklist check</strong>: Evaluates <code>ClientBlacklist</code> before authentication (immediately rejects matching <code>clientId</code> or client IP addresses).</li>
  <li><strong>Fast path (<code>tryAuthenticateFast</code>)</strong>: When hitting the Caffeine cache (default max <code>200,000</code> entries, TTL <code>jmqx.auth.cacheMillis</code> default <code>60000ms</code>), <code>allow_all</code>, or the resident built-in database handle, the result returns directly on the Netty EventLoop with <strong>zero thread hops</strong>.</li>
  <li><strong>Virtual-thread bulkhead (<code>VirtualThreadBulkheadExecutor</code>)</strong>: On cache miss, requests execute asynchronously inside an isolated virtual-thread bulkhead (default max concurrency <code>256</code>), preventing slow external DB / HTTP backends from blocking IO threads.</li>
  <li><strong>Chain ordering</strong>: Evaluates providers sequentially according to <code>jmqx.auth.chain</code> (comma-separated). Leaving it empty disables authenticators and allows connections by default.</li>
</ol>

<h2 id="auth-builtin">Built-In Database (<code>built_in_database</code>)</h2>
<p>Stored in the <code>cf_builtin_auth</code> column family of the unified RocksDB engine with a resident handle and read-through cache. Users can be added manually or imported in bulk through the Vue 3 admin console.</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  auth:
    chain: built_in_database
    cacheMillis: 60000
    builtInDatabase:
      accountType: username          # username or clientId
      passwordHashAlgorithm: sha256  # sha256 / md5 / bcrypt, etc.
      saltPosition: suffix           # prefix / suffix</code></pre>
</div>

<h2 id="auth-redis">Redis Authentication (Multiplexed Lettuce Connection)</h2>
<p><code>RedisAuthProvider</code> reuses a single persistent <code>LettuceRedisClient</code> TCP connection (via async <code>getAsync</code>) and fetches the expected password at key <code>{keyPrefix}:{username}</code>:</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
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

# Redis data example:
# SET jmqx:auth:device-01 "secret-pass"</code></pre>
</div>

<h2 id="auth-db">MySQL / PostgreSQL Authentication (HikariCP Pool)</h2>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  auth:
    chain: mysql   # or postgresql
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

<h2 id="auth-http">External HTTP Authentication & Chaining</h2>
<p>Supports custom HTTP methods, headers, JSON template variables (<code>\${username}</code>, <code>\${password}</code>), TLS, connection pooling, and rate limiting:</p>
<div class="code-block">
  <div class="code-head"><span>config/security-auth.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>jmqx:
  auth:
    # Order from highest hit-rate / lowest latency to external fallback sources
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
    group: "Security & Access Control",
    title: "Authorization (ACL) & Blacklist",
    breadcrumb: "Security & Access Control / Authorization (ACL)",
    lead: "Control which topics each client is allowed or denied to PUBLISH or SUBSCRIBE to using local files, single-round-trip Redis MGET lookups, or HTTP callbacks, backed by a 500k Caffeine cache and virtual-thread bulkheads to keep hot-path latency low.",
    source: "jmqx-plugin/src/main/java/com/jmqx/acl/RedisAclAuthorizer.java",
    html: `
<h2 id="acl-pipeline">ACL Evaluation Pipeline</h2>
<ul>
  <li><strong>Chain & fallback</strong>: Evaluates authorizers in <code>jmqx.acl.chain</code> order and stops on the first <code>ALLOW</code> or <code>DENY</code>. If every provider returns <code>NOT_FOUND</code>, <code>jmqx.acl.defaultAllow</code> applies (default <code>false</code>, following least privilege).</li>
  <li><strong>Superuser short-circuit</strong>: Sessions marked <code>superuser=true</code> by the built-in database or admin login bypass ACL checks directly.</li>
  <li><strong>Cache & concurrency isolation</strong>: <code>CachedAclAuthorizer</code> caches up to <code>500,000</code> entries by default. Cache misses are isolated into a virtual-thread bulkhead with max concurrency <code>512</code>, while <code>ChannelTaskSequencer</code> strictly preserves per-channel publish ordering.</li>
</ul>

<h2 id="acl-file">Local Rule File (<code>file</code>)</h2>
<p><code>FileAclAuthorizer</code> has zero external dependencies and implements the <code>tryAuthorizeFast</code> fast path directly. Each line follows <code>&lt;allow|deny&gt; &lt;publish|subscribe|all&gt; &lt;username|*&gt; &lt;topicFilter&gt;</code>, supporting <code>#</code> comments and <code>+</code> / <code>#</code> topic wildcards:</p>
<div class="code-block">
  <div class="code-head"><span>acl-rules.txt</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code># Allow device to publish its own telemetry
allow publish device-01 sensors/device-01/#
# Allow backend service to subscribe to all sensors
allow subscribe backend sensors/+/data
# Deny regular users from publishing to system topics
deny publish * $SYS/#
# Allow all other subscriptions under public/
allow subscribe * public/#</code></pre>
</div>

<h2 id="acl-redis">Redis ACL (Single <code>MGET</code> for 6 Candidate Keys)</h2>
<p>v2 collapses up to 6 legacy serial socket calls into <strong>a single <code>MGET</code> over one persistent Lettuce connection</strong>, matching in fixed precedence order from most specific to wildcard (accepted values: <code>allow/true/1</code> or <code>deny/false/0</code>):</p>
<div class="doc-table-wrap">
  <table class="doc-table">
    <thead><tr><th>Priority</th><th>Redis Key Pattern</th><th>Description</th></tr></thead>
    <tbody>
      <tr><td>1</td><td><code>{prefix}:{action}:{username}:{topic}</code></td><td>Most specific: exact action + user + topic</td></tr>
      <tr><td>2</td><td><code>{prefix}:{action}:{username}:*</code></td><td>Exact action + user + all topics</td></tr>
      <tr><td>3</td><td><code>{prefix}:{action}:*:{topic}</code></td><td>Exact action + all users + exact topic</td></tr>
      <tr><td>4</td><td><code>{prefix}:{action}:*:*</code></td><td>Global rule for an exact action</td></tr>
      <tr><td>5</td><td><code>{prefix}:*:{username}:{topic}</code></td><td>All actions + user + topic</td></tr>
      <tr><td>6</td><td><code>{prefix}:*:*:*</code></td><td>Global fallback rule</td></tr>
    </tbody>
  </table>
</div>
<div class="code-block">
  <div class="code-head"><span>bash (Redis CLI example)</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
  <pre><code>SET jmqx:acl:publish:device-01:sensors/room1/data allow
SET jmqx:acl:subscribe:device-01:* deny</code></pre>
</div>

<h2 id="acl-http">HTTP ACL Configuration</h2>
<div class="code-block">
  <div class="code-head"><span>config/security-acl.yaml</span><button type="button" class="copy-btn" data-copy>Copy</button></div>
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

<h2 id="acl-blacklist">Blacklist & Cluster-Wide Blocking</h2>
<p>When a <code>clientId</code> or client IP is added via the admin console's Blacklist page or API, the change replicates to every cluster node through the <code>admin.security.blacklist</code> Raft namespace. New connections are rejected immediately, and existing connections can be disconnected right away using the kickout endpoint.</p>
`
  }
];
