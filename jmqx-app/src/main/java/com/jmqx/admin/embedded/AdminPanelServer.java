/*
 * Copyright 2026 The JMQX Authors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package com.jmqx.admin.embedded;

import com.jmqx.broker.core.SecurityPipelineMetrics;
import com.jmqx.observability.BrokerMetricsRegistry;
import com.jmqx.observability.GracefulDrainController;
import com.jmqx.router.SubscriptionRegistry;
import com.jmqx.session.SessionRegistry;
import com.jmqx.transport.ConnectionMetrics;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import com.sun.net.httpserver.HttpsConfigurator;
import com.sun.net.httpserver.HttpsServer;
import io.netty.handler.ssl.JdkSslContext;
import io.netty.handler.ssl.SslContextBuilder;
import io.netty.handler.ssl.SslProvider;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import javax.net.ssl.SSLContext;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.function.Supplier;
import java.util.logging.Logger;

/**
 * Embedded JMQX admin panel HTTP/HTTPS server.
 *
 * <p>Serves console static assets, health/readiness/Prometheus probes, authentication/CSRF
 * enforcement, and delegates API traffic to {@link AdminApiV1Handler} and {@link AdminApiV2Router}.</p>
 */
public class AdminPanelServer {
    private static final Logger LOG = Logger.getLogger(AdminPanelServer.class.getName());
    private static final MediaType OCTET_STREAM_MEDIA_TYPE = MediaType.get("application/octet-stream");
    /** Header carrying the shared secret that lets node-to-node callers use the internal reporting API. */
    public static final String INTERNAL_TOKEN_HEADER = "X-Jmqx-Internal-Token";
    public static final int DEFAULT_MAX_REQUEST_BODY_BYTES = 1024 * 1024;
    private static final String STATIC_ROOT = "admin/static";

    /**
     * Transport and login policy of the console: TLS files, session token lifetimes, and the
     * failed-login lockout. Applied with {@link #configure(Options)} before {@link #start()}.
     */
    public record Options(
        boolean tlsEnabled,
        String tlsCertChainFile,
        String tlsPrivateKeyFile,
        String tlsPrivateKeyPassword,
        long sessionIdleTimeoutSeconds,
        long sessionAbsoluteTimeoutSeconds,
        int sessionMaxSessions,
        int loginMaxFailures,
        long loginWindowSeconds,
        long loginBaseLockSeconds,
        long loginMaxLockSeconds
    ) {
        public static Options defaults() {
            return new Options(false, "", "", "", 1800L, 43200L, 100, 5, 60L, 30L, 600L);
        }

        public Options normalize() {
            return new Options(
                tlsEnabled,
                tlsCertChainFile == null ? "" : tlsCertChainFile.trim(),
                tlsPrivateKeyFile == null ? "" : tlsPrivateKeyFile.trim(),
                tlsPrivateKeyPassword == null ? "" : tlsPrivateKeyPassword.trim(),
                Math.max(1L, sessionIdleTimeoutSeconds),
                Math.max(1L, sessionAbsoluteTimeoutSeconds),
                Math.max(1, sessionMaxSessions),
                Math.max(1, loginMaxFailures),
                Math.max(1L, loginWindowSeconds),
                Math.max(1L, loginBaseLockSeconds),
                Math.max(1L, loginMaxLockSeconds)
            );
        }
    }

    private volatile Options options = Options.defaults();
    private final String host;
    private final int port;
    private final String basePath;
    private final String backendBaseUrl;
    private final AdminAuthRuntime adminAuthRuntime;
    private final AdminConsoleAuth consoleAuth;
    private final String defaultClusterId;
    private final AdminStateRepository stateStore;
    private final BuiltInDatabaseUserService builtInDatabaseUserService;
    private final AdminApiV1Handler apiV1Handler;
    private final OkHttpClient httpClient;

    private volatile String internalToken = "";
    private volatile int maxRequestBodyBytes = DEFAULT_MAX_REQUEST_BODY_BYTES;
    private HttpServer server;
    private volatile int boundPort;
    private volatile BrokerMetricsRegistry metricsRegistry;
    private volatile GracefulDrainController drainController;
    private volatile AdminApiV2Router apiV2Router;
    private volatile boolean endpointsReady = true;

    public AdminPanelServer(
        String host,
        int port,
        String basePath,
        String backendBaseUrl,
        AdminAuthRuntime adminAuthRuntime,
        String defaultClusterId,
        String nodeId,
        String nodeIp,
        String nodeRole,
        SessionRegistry sessionRegistry,
        SubscriptionRegistry subscriptionRegistry,
        ConnectionMetrics connectionMetrics,
        Supplier<SecurityPipelineMetrics.Snapshot> securityMetricsSupplier,
        AdminStateRepository stateStore,
        EmbeddedAdminStateStore.SecurityConfig initialSecurityConfig,
        EmbeddedAdminStateStore.ClusterConfig initialClusterConfig,
        EmbeddedAdminStateStore.BridgeConfig initialBridgeConfig,
        SecurityConfigUpdater securityConfigUpdater,
        ClusterConfigUpdater clusterConfigUpdater,
        BridgeConfigUpdater bridgeConfigUpdater,
        ClientKickUpdater clientKickUpdater,
        BlacklistUpdater blacklistUpdater,
        BuiltInDatabaseUsersUpdater builtInDatabaseUsersUpdater,
        BuiltInDatabaseUserService builtInDatabaseUserService
    ) {
        this.host = (host == null || host.isBlank()) ? "127.0.0.1" : host.trim();
        this.port = port < 0 ? 18081 : port;
        this.basePath = normalizeBasePath(basePath);
        this.backendBaseUrl = stripTrailingSlash(backendBaseUrl == null || backendBaseUrl.isBlank()
            ? "http://127.0.0.1:18080"
            : backendBaseUrl.trim());
        this.adminAuthRuntime = adminAuthRuntime == null ? new AdminAuthRuntime(AdminAuthRuntime.Config.defaults()) : adminAuthRuntime;
        this.consoleAuth = new AdminConsoleAuth(this.adminAuthRuntime, () -> internalToken, options);
        this.defaultClusterId = AdminApiV1JsonMapper.normalize(defaultClusterId, "default");
        String resolvedNodeId = AdminApiV1JsonMapper.normalize(nodeId, "node-1");
        String resolvedNodeIp = AdminApiV1JsonMapper.normalize(nodeIp, "unknown");
        String resolvedNodeRole = AdminApiV1JsonMapper.normalize(nodeRole, "CORE");
        this.stateStore = stateStore == null ? new EmbeddedAdminStateStore() : stateStore;
        this.builtInDatabaseUserService = builtInDatabaseUserService == null
            ? new BuiltInDatabaseUserService()
            : builtInDatabaseUserService;
        if (!this.stateStore.hasAdminAuthConfig()) {
            this.stateStore.setAdminAuthConfig(this.adminAuthRuntime.current());
        } else {
            this.adminAuthRuntime.update(this.stateStore.getAdminAuthConfig());
        }
        this.stateStore.createCluster(this.defaultClusterId, "默认集群", resolvedNodeIp + ":7800");
        if (initialSecurityConfig != null && !this.stateStore.hasSecurityConfig(this.defaultClusterId)) {
            this.stateStore.setSecurityConfig(this.defaultClusterId, initialSecurityConfig);
        }
        if (initialClusterConfig != null && !this.stateStore.hasClusterConfig(this.defaultClusterId)) {
            this.stateStore.setClusterConfig(this.defaultClusterId, initialClusterConfig);
        }
        if (initialBridgeConfig != null && !this.stateStore.hasBridgeConfig(this.defaultClusterId)) {
            this.stateStore.setBridgeConfig(this.defaultClusterId, initialBridgeConfig);
        }
        BuiltInDatabaseUsersUpdater resolvedUsersUpdater = builtInDatabaseUsersUpdater == null
            ? new LocalBuiltInDatabaseUsersUpdater()
            : builtInDatabaseUsersUpdater;
        this.apiV1Handler = new AdminApiV1Handler(
            this.adminAuthRuntime,
            this.consoleAuth,
            this.defaultClusterId,
            resolvedNodeId,
            resolvedNodeIp,
            resolvedNodeRole,
            sessionRegistry,
            subscriptionRegistry,
            connectionMetrics,
            securityMetricsSupplier,
            this.stateStore,
            this.builtInDatabaseUserService,
            securityConfigUpdater == null ? (clusterId, config) -> { } : securityConfigUpdater,
            clusterConfigUpdater == null ? (clusterId, config) -> { } : clusterConfigUpdater,
            bridgeConfigUpdater == null ? (clusterId, config) -> { } : bridgeConfigUpdater,
            clientKickUpdater == null ? (clusterId, clientId) -> { } : clientKickUpdater,
            blacklistUpdater == null ? new BlacklistUpdater() { } : blacklistUpdater,
            resolvedUsersUpdater
        );
        this.httpClient = new OkHttpClient.Builder()
            .connectTimeout(Duration.ofSeconds(2))
            .callTimeout(Duration.ofSeconds(5))
            .build();
    }

    public void setEndpointsReady(boolean endpointsReady) {
        this.endpointsReady = endpointsReady;
    }

    public boolean isEndpointsReady() {
        return endpointsReady;
    }

    public void setMetricsRegistry(BrokerMetricsRegistry metricsRegistry) {
        this.metricsRegistry = metricsRegistry;
    }

    public void setDrainController(GracefulDrainController drainController) {
        this.drainController = drainController;
    }

    public void setApiV2Router(AdminApiV2Router apiV2Router) {
        this.apiV2Router = apiV2Router;
    }

    public int boundPort() {
        return boundPort;
    }

    /**
     * Sets the shared secret accepted on {@link #INTERNAL_TOKEN_HEADER} for the internal reporting API.
     * Blank disables token access; admin credentials always work.
     */
    public void setInternalToken(String internalToken) {
        this.internalToken = internalToken == null ? "" : internalToken.trim();
    }

    /** Sets the maximum accepted request body size in bytes; larger bodies are rejected with 413. */
    public void setMaxRequestBodyBytes(int maxRequestBodyBytes) {
        this.maxRequestBodyBytes = Math.max(1024, maxRequestBodyBytes);
    }

    /** Applies TLS / session / lockout settings; must be called before {@link #start()}. */
    public void configure(Options options) {
        Options normalized = (options == null ? Options.defaults() : options).normalize();
        this.options = normalized;
        this.consoleAuth.configure(normalized);
    }

    public void start() {
        if (server != null) {
            return;
        }
        Options current = options;
        try {
            SSLContext sslContext = current.tlsEnabled() ? buildSslContext(current) : null;
            server = sslContext == null
                ? HttpServer.create(new InetSocketAddress(host, port), 0)
                : HttpsServer.create(new InetSocketAddress(host, port), 0);
            if (server instanceof HttpsServer httpsServer) {
                httpsServer.setHttpsConfigurator(new HttpsConfigurator(sslContext));
            }
            boundPort = server.getAddress().getPort();
            server.createContext("/", new RootHandler());
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            LOG.info(() -> "[ADMIN-PANEL] started at " + (sslContext == null ? "http" : "https") + "://" + host + ":"
                + boundPort + basePath + ", backend=" + backendBaseUrl);
        } catch (IOException exception) {
            throw new RuntimeException("failed to start admin panel server", exception);
        }
    }

    public void stop() {
        if (server != null) {
            server.stop(0);
            server = null;
        }
        stateStore.close();
    }

    static String extractString(String body, String key) {
        return AdminApiV1JsonMapper.extractString(body, key);
    }

    static String escape(String value) {
        return AdminApiV1JsonMapper.escape(value);
    }

    static void writeJson(HttpExchange exchange, int code, String json) throws IOException {
        write(exchange, code, "application/json; charset=UTF-8", json.getBytes(StandardCharsets.UTF_8));
    }

    private final class RootHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            try {
                String path = exchange.getRequestURI().getPath();
                if ("/healthz".equals(path)) {
                    writeJson(exchange, 200, "{\"status\":\"UP\"}");
                    return;
                }
                if ("/readyz".equals(path)) {
                    GracefulDrainController dc = drainController;
                    if (dc != null && dc.isDraining()) {
                        writeJson(exchange, 503, "{\"status\":\"DRAINING\",\"remainingSessions\":"
                            + dc.status().remainingSessions() + "}");
                    } else if (!endpointsReady) {
                        writeJson(exchange, 503, "{\"status\":\"STARTING\"}");
                    } else {
                        writeJson(exchange, 200, "{\"status\":\"READY\"}");
                    }
                    return;
                }
                if ("/metrics".equals(path)) {
                    BrokerMetricsRegistry mr = metricsRegistry;
                    if (mr == null) {
                        write(exchange, 503, "text/plain; charset=UTF-8", "metrics unavailable".getBytes(StandardCharsets.UTF_8));
                    } else {
                        write(exchange, 200, "text/plain; version=0.0.4; charset=utf-8",
                            mr.scrape().getBytes(StandardCharsets.UTF_8));
                    }
                    return;
                }
                if (isApiPath(path)) {
                    handleApi(exchange);
                    return;
                }
                if ("/".equals(path)) {
                    redirect(exchange, basePath + "/");
                    return;
                }
                if (path.startsWith(basePath)) {
                    serveStatic(exchange, path);
                    return;
                }
                if (path.startsWith("/webjars/")) {
                    proxy(exchange);
                    return;
                }
                write(exchange, 404, "text/plain; charset=UTF-8", "Not Found".getBytes(StandardCharsets.UTF_8));
            } catch (RequestBodyTooLargeException exception) {
                exchange.getResponseHeaders().set("Connection", "close");
                writeJson(exchange, 413, "{\"error\":\"request body too large\"}");
            } catch (Exception exception) {
                byte[] body = ("Admin panel error: " + exception.getMessage()).getBytes(StandardCharsets.UTF_8);
                write(exchange, 500, "text/plain; charset=UTF-8", body);
            }
        }
    }

    private void handleApi(HttpExchange exchange) throws IOException {
        String path = normalizeApiPath(exchange.getRequestURI().getPath());
        boolean internalApi = path.startsWith("/api/v1/internal/");
        String method = exchange.getRequestMethod().toUpperCase();
        if (!"GET".equals(method) && !"HEAD".equals(method) && !"OPTIONS".equals(method)
            && AdminConsoleAuth.isCrossSiteRequest(exchange)) {
            writeJson(exchange, 403, "{\"error\":\"cross-site request refused\"}");
            return;
        }
        String clientKey = AdminApiV1Handler.resolveAuditSource(exchange);
        if ("/api/v1/admin/login".equals(path) && "POST".equals(method)) {
            AdminConsoleAuth.LoginAttempt attempt = consoleAuth.login(
                new String(readRequestBody(exchange), StandardCharsets.UTF_8), clientKey);
            if (attempt.username() != null) {
                apiV1Handler.appendAuditLog(defaultClusterId, "admin.login", attempt.username() + "@" + clientKey, null, null);
            }
            if (attempt.lockedOut()) {
                exchange.getResponseHeaders().set("Retry-After", String.valueOf(attempt.retryAfterSeconds()));
            }
            writeJson(exchange, attempt.status(), attempt.json());
            return;
        }
        AdminPrincipal adminPrincipal = consoleAuth.authenticate(exchange, clientKey);
        if (adminPrincipal == null && internalApi) {
            adminPrincipal = consoleAuth.internalTokenPrincipal(exchange);
        }
        if (adminAuthRuntime.isAuthRequired() && adminPrincipal == null) {
            long retryAfter = consoleAuth.retryAfterSeconds(clientKey);
            if (retryAfter > 0L) {
                exchange.getResponseHeaders().set("Retry-After", String.valueOf(retryAfter));
            }
            exchange.getResponseHeaders().set("WWW-Authenticate", "Basic realm=\"JMQX Admin\"");
            writeJson(exchange, 401, retryAfter > 0L
                ? "{\"error\":\"too many failed login attempts\",\"retryAfterSeconds\":" + retryAfter + "}"
                : "{\"error\":\"unauthorized\"}");
            return;
        }
        Map<String, String> query = AdminApiV1JsonMapper.parseQuery(exchange.getRequestURI().getRawQuery());
        String clusterId = AdminApiV1JsonMapper.normalize(query.get("clusterId"), defaultClusterId);
        String body = new String(readRequestBody(exchange), StandardCharsets.UTF_8);

        if (path.startsWith("/api/v2/")) {
            AdminApiV2Router router = apiV2Router;
            if (router == null) {
                writeJson(exchange, 503, "{\"error\":\"api v2 unavailable\"}");
                return;
            }
            router.tryHandle(method, path, query, body, (status, json) -> writeJson(exchange, status, json));
            return;
        }
        apiV1Handler.handle(exchange, method, path, query, clusterId, body, clientKey, adminPrincipal);
    }

    private void serveStatic(HttpExchange exchange, String rawPath) throws IOException {
        String resourcePath = normalizeStaticPath(rawPath.substring(basePath.length()));
        if (resourcePath == null) {
            write(exchange, 404, "text/plain; charset=UTF-8", "Not Found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        InputStream stream = AdminPanelServer.class.getClassLoader().getResourceAsStream(STATIC_ROOT + resourcePath);
        if (stream == null) {
            write(exchange, 404, "text/plain; charset=UTF-8", "Not Found".getBytes(StandardCharsets.UTF_8));
            return;
        }
        write(exchange, 200, contentType(resourcePath), readAll(stream, Integer.MAX_VALUE));
    }

    /**
     * Resolves an asset path below {@code admin/static} without touching the file system,
     * rejecting traversal above root and control characters.
     */
    private static String normalizeStaticPath(String requested) {
        if (requested == null) {
            return null;
        }
        ArrayDeque<String> segments = new ArrayDeque<>();
        for (String segment : requested.replace('\\', '/').split("/")) {
            if (segment.isEmpty() || ".".equals(segment)) {
                continue;
            }
            if ("..".equals(segment)) {
                if (segments.pollLast() == null) {
                    return null;
                }
                continue;
            }
            segments.addLast(segment);
        }
        if (segments.isEmpty()) {
            return "/index.html";
        }
        String resolved = "/" + String.join("/", segments);
        for (int i = 0; i < resolved.length(); i++) {
            if (resolved.charAt(i) < 0x20) {
                return null;
            }
        }
        return resolved;
    }

    private boolean isApiPath(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        return path.startsWith("/api/v1/")
            || "/api/v1".equals(path)
            || path.startsWith(basePath + "/api/v1/")
            || (basePath + "/api/v1").equals(path)
            || path.startsWith("/api/v2/")
            || path.startsWith(basePath + "/api/v2/");
    }

    private String normalizeApiPath(String path) {
        if (path == null || path.isBlank()) {
            return path;
        }
        String prefixedV2Path = basePath + "/api/v2";
        if (path.startsWith(prefixedV2Path + "/")) {
            return path.substring(basePath.length());
        }
        String prefixedApiPath = basePath + "/api/v1";
        if (path.equals(prefixedApiPath)) {
            return "/api/v1";
        }
        if (path.startsWith(prefixedApiPath + "/")) {
            return path.substring(basePath.length());
        }
        return path;
    }

    private void proxy(HttpExchange exchange) throws IOException {
        URI uri = exchange.getRequestURI();
        String target = backendBaseUrl + uri.getPath();
        if (uri.getQuery() != null && !uri.getQuery().isBlank()) {
            target += "?" + uri.getQuery();
        }
        byte[] requestBody = readRequestBody(exchange);
        Request.Builder builder = new Request.Builder().url(URI.create(target).toString());
        String method = exchange.getRequestMethod();
        if ("GET".equalsIgnoreCase(method)) {
            builder.get();
        } else {
            builder.method(method, RequestBody.create(requestBody, OCTET_STREAM_MEDIA_TYPE));
        }
        String contentType = exchange.getRequestHeaders().getFirst("Content-Type");
        if (contentType != null && !contentType.isBlank()) {
            builder.header("Content-Type", contentType);
        }
        try (Response response = httpClient.newCall(builder.build()).execute()) {
            Headers headers = exchange.getResponseHeaders();
            for (String name : response.headers().names()) {
                if (!"transfer-encoding".equalsIgnoreCase(name)) {
                    headers.put(name, response.headers(name));
                }
            }
            byte[] responseBody = response.body() == null ? new byte[0] : response.body().bytes();
            write(exchange, response.code(), headers.getFirst("Content-Type"), responseBody);
        } catch (Exception exception) {
            write(exchange, 502, "text/plain; charset=UTF-8",
                ("Proxy failed: " + exception.getMessage()).getBytes(StandardCharsets.UTF_8));
        }
    }

    private byte[] readRequestBody(HttpExchange exchange) throws IOException {
        int limit = maxRequestBodyBytes;
        String declared = exchange.getRequestHeaders().getFirst("Content-Length");
        if (declared != null) {
            try {
                if (Long.parseLong(declared.trim()) > limit) {
                    throw new RequestBodyTooLargeException("Content-Length " + declared + " exceeds " + limit);
                }
            } catch (NumberFormatException ignored) {
                // Bounded read below still enforces the limit.
            }
        }
        return readAll(exchange.getRequestBody(), limit);
    }

    private static SSLContext buildSslContext(Options options) {
        if (options.tlsCertChainFile().isBlank() || options.tlsPrivateKeyFile().isBlank()) {
            throw new IllegalArgumentException(
                "jmqx.admin.panel.tls.enabled needs jmqx.admin.panel.tls.certChainFile and privateKeyFile");
        }
        File certChain = new File(options.tlsCertChainFile());
        File privateKey = new File(options.tlsPrivateKeyFile());
        try {
            SslContextBuilder builder = SslContextBuilder.forServer(certChain, privateKey).sslProvider(SslProvider.JDK);
            io.netty.handler.ssl.SslContext nettyContext = builder.build();
            return ((JdkSslContext) nettyContext).context();
        } catch (Exception exception) {
            throw new IllegalStateException("failed to load the admin console TLS material ("
                + certChain + ", " + privateKey + "): " + exception.getMessage(), exception);
        }
    }

    private static byte[] readAll(InputStream inputStream, int maxBytes) throws IOException {
        try (InputStream in = inputStream; ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                if (read > 0) {
                    if (out.size() + read > maxBytes) {
                        throw new RequestBodyTooLargeException("request body exceeds " + maxBytes + " bytes");
                    }
                    out.write(buffer, 0, read);
                }
            }
            return out.toByteArray();
        }
    }

    private static void redirect(HttpExchange exchange, String location) throws IOException {
        exchange.getResponseHeaders().set("Location", location);
        exchange.sendResponseHeaders(302, -1);
        exchange.close();
    }

    private static void write(HttpExchange exchange, int code, String contentType, byte[] body) throws IOException {
        if (contentType != null && !contentType.isBlank()) {
            exchange.getResponseHeaders().set("Content-Type", contentType);
        }
        exchange.sendResponseHeaders(code, body.length);
        try (OutputStream outputStream = exchange.getResponseBody()) {
            outputStream.write(body);
        }
    }

    private static String contentType(String path) {
        if (path.endsWith(".html")) {
            return "text/html; charset=UTF-8";
        }
        if (path.endsWith(".js")) {
            return "application/javascript; charset=UTF-8";
        }
        if (path.endsWith(".css")) {
            return "text/css; charset=UTF-8";
        }
        if (path.endsWith(".json")) {
            return "application/json; charset=UTF-8";
        }
        return "application/octet-stream";
    }

    private static String normalizeBasePath(String value) {
        if (value == null || value.isBlank()) {
            return "/admin";
        }
        String normalized = value.trim();
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        if (normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized.isBlank() ? "/admin" : normalized;
    }

    private static String stripTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private final class LocalBuiltInDatabaseUsersUpdater implements BuiltInDatabaseUsersUpdater {
        @Override
        public void upsert(
            String clusterId,
            EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config,
            String userId,
            String password,
            boolean superuser
        ) {
            builtInDatabaseUserService.upsertUser(config, userId, password, superuser);
        }

        @Override
        public int importUsers(
            String clusterId,
            EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config,
            List<BuiltInDatabaseUserService.UserInput> users
        ) {
            return builtInDatabaseUserService.importUsers(config, users);
        }

        @Override
        public void delete(String clusterId, String userId) {
            builtInDatabaseUserService.deleteUser(userId);
        }

        @Override
        public void deleteAll(String clusterId) {
            builtInDatabaseUserService.deleteAllUsers();
        }
    }

    /** Signals a request body above the configured limit; mapped to HTTP 413 by the root handler. */
    static final class RequestBodyTooLargeException extends IOException {
        private static final long serialVersionUID = 1L;

        RequestBodyTooLargeException(String message) {
            super(message);
        }
    }

    @FunctionalInterface
    public interface SecurityConfigUpdater {
        void apply(String clusterId, EmbeddedAdminStateStore.SecurityConfig config);
    }

    @FunctionalInterface
    public interface ClusterConfigUpdater {
        void apply(String clusterId, EmbeddedAdminStateStore.ClusterConfig config);
    }

    @FunctionalInterface
    public interface BridgeConfigUpdater {
        void apply(String clusterId, EmbeddedAdminStateStore.BridgeConfig config);
    }

    @FunctionalInterface
    public interface ClientKickUpdater {
        void apply(String clusterId, String clientId);
    }

    public interface BlacklistUpdater {
        default void upsert(String clusterId, EmbeddedAdminStateStore.BlacklistEntry entry) {
        }

        default void delete(String clusterId, String type, String value) {
        }
    }

    public interface BuiltInDatabaseUsersUpdater {
        default void upsert(
            String clusterId,
            EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config,
            String userId,
            String password,
            boolean superuser
        ) {
        }

        default int importUsers(
            String clusterId,
            EmbeddedAdminStateStore.AuthBuiltInDatabaseConfig config,
            List<BuiltInDatabaseUserService.UserInput> users
        ) {
            return 0;
        }

        default void delete(String clusterId, String userId) {
        }

        default void deleteAll(String clusterId) {
        }
    }
}
