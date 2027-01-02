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

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.transport.ConnectionMetrics;
import io.netty.handler.ssl.util.SelfSignedCertificate;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.io.InputStream;
import java.net.URI;
import java.net.URL;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.function.UnaryOperator;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Every admin API, including the node-to-node reporting endpoints under {@code /api/v1/internal/},
 * requires a principal (session token, Basic credentials or the internal token), request bodies are
 * bounded, password guessing is locked out, cross-site pages cannot act and the console port can
 * be served over TLS.
 */
class AdminPanelServerSecurityTest {
    private static final String INTERNAL_TOKEN = "cluster-secret-token";
    private static final int MAX_BODY_BYTES = 64 * 1024;
    private static final ObjectMapper JSON = new ObjectMapper();

    private AdminPanelServer server;
    private String base;
    private String adminAuth;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        server = newServer(AdminPanelServer.Options.defaults());
        server.setInternalToken(INTERNAL_TOKEN);
        server.setMaxRequestBodyBytes(MAX_BODY_BYTES);
        server.start();
        base = "http://127.0.0.1:" + server.boundPort();
        adminAuth = "Basic " + Base64.getEncoder().encodeToString("admin:secret".getBytes(StandardCharsets.UTF_8));
    }

    private static AdminPanelServer newServer(AdminPanelServer.Options options) {
        AdminAuthRuntime authRuntime = new AdminAuthRuntime(new AdminAuthRuntime.Config("admin", "secret", "super_admin"));
        AdminPanelServer created = new AdminPanelServer(
            "127.0.0.1",
            0,
            "/admin",
            "http://127.0.0.1:18080",
            authRuntime,
            "default",
            "node-1",
            "127.0.0.1",
            "CORE",
            new LocalSessionRegistry(),
            new LocalSubscriptionRegistry(),
            new ConnectionMetrics(),
            () -> null,
            new EmbeddedAdminStateStore(),
            null, null, null, null, null, null, null, null, null, null
        );
        created.configure(options);
        return created;
    }

    @AfterEach
    void stopServer() {
        server.stop();
    }

    @Test
    void internalReportingApiRequiresAdminCredentialsOrTheInternalToken() throws Exception {
        String path = "/api/v1/internal/clients";
        String body = "[{\"clientId\":\"probe-x\"}]";

        // Anonymous access is gone.
        HttpResponse<String> anonymous = post(path, b -> b.header("Content-Type", "application/json"), body);
        assertEquals(401, anonymous.statusCode(), anonymous.body());

        // A wrong token is as good as none.
        HttpResponse<String> wrongToken = post(path, b -> b
            .header("Content-Type", "application/json")
            .header(AdminPanelServer.INTERNAL_TOKEN_HEADER, "not-the-token"), body);
        assertEquals(401, wrongToken.statusCode(), wrongToken.body());

        // The shared token authenticates node-to-node reporters.
        HttpResponse<String> withToken = post(path, b -> b
            .header("Content-Type", "application/json")
            .header(AdminPanelServer.INTERNAL_TOKEN_HEADER, INTERNAL_TOKEN), body);
        assertEquals(200, withToken.statusCode(), withToken.body());

        // Admin credentials keep working, so existing reporters need no configuration change.
        HttpResponse<String> withAdmin = post(path, b -> b
            .header("Content-Type", "application/json")
            .header("Authorization", adminAuth), body);
        assertEquals(200, withAdmin.statusCode(), withAdmin.body());
    }

    @Test
    void internalTokenDoesNotUnlockTheRestOfTheAdminApi() throws Exception {
        HttpResponse<String> response = post("/api/v1/blacklist", b -> b
            .header("Content-Type", "application/json")
            .header(AdminPanelServer.INTERNAL_TOKEN_HEADER, INTERNAL_TOKEN), "[{\"type\":\"clientId\",\"value\":\"x\"}]");
        assertEquals(401, response.statusCode(), response.body());
    }

    @Test
    void oversizedRequestBodiesAreRejected() throws Exception {
        // Declared Content-Length above the limit is refused before the body is read.
        String tooLarge = "x".repeat(MAX_BODY_BYTES + 1);
        HttpResponse<String> declared = post("/api/v1/internal/clients", b -> b
            .header("Content-Type", "application/json")
            .header(AdminPanelServer.INTERNAL_TOKEN_HEADER, INTERNAL_TOKEN), tooLarge);
        assertEquals(413, declared.statusCode(), declared.body());

        // Bodies within the limit still go through.
        HttpResponse<String> fine = post("/api/v1/internal/clients", b -> b
            .header("Content-Type", "application/json")
            .header(AdminPanelServer.INTERNAL_TOKEN_HEADER, INTERNAL_TOKEN), "[{\"clientId\":\"probe-y\"}]");
        assertEquals(200, fine.statusCode(), fine.body());
    }

    @Test
    void loginIssuesSessionTokensInsteadOfKeepingThePassword() throws Exception {
        HttpResponse<String> wrong = post("/api/v1/admin/login", AdminPanelServerSecurityTest::json,
            "{\"username\":\"admin\",\"password\":\"nope\"}");
        assertEquals(401, wrong.statusCode(), wrong.body());

        HttpResponse<String> login = post("/api/v1/admin/login", AdminPanelServerSecurityTest::json,
            "{\"username\":\"admin\",\"password\":\"secret\"}");
        assertEquals(200, login.statusCode(), login.body());
        JsonNode payload = JSON.readTree(login.body());
        String token = payload.path("token").asText();
        assertFalse(token.isBlank(), "login must hand out a token");
        assertEquals("admin", payload.path("username").asText());
        assertTrue(payload.path("expiresAt").asLong() > System.currentTimeMillis(), "the token carries its expiry");
        assertFalse(login.body().contains("secret"), "the password never comes back");

        // The token alone carries admin rights.
        HttpResponse<String> session = send("GET", "/api/v1/admin/session", b -> b.header("Authorization", "Bearer " + token), null);
        assertEquals(200, session.statusCode(), session.body());
        assertTrue(session.body().contains("\"username\":\"admin\""), session.body());
        assertTrue(session.body().contains("\"expiresAt\":"), session.body());
        assertFalse(session.body().contains("\"expiresAt\":null"), "a token session reports when it expires");

        // An unknown token is as good as none.
        assertEquals(401, send("GET", "/api/v1/admin/session", b -> b.header("Authorization", "Bearer not-a-token"), null).statusCode());

        // Logout revokes it.
        assertEquals(200, send("POST", "/api/v1/admin/logout", b -> b.header("Authorization", "Bearer " + token), "{}").statusCode());
        assertEquals(401, send("GET", "/api/v1/admin/session", b -> b.header("Authorization", "Bearer " + token), null).statusCode(),
            "a logged-out token must not work anymore");
    }

    @Test
    void aPasswordChangeEndsEverySession() throws Exception {
        String token = login("secret");
        HttpResponse<String> changed = send("PUT", "/api/v1/admin/password", b -> b.header("Authorization", "Bearer " + token),
            "{\"currentPassword\":\"secret\",\"newPassword\":\"new-secret\",\"confirmPassword\":\"new-secret\"}");
        assertEquals(200, changed.statusCode(), changed.body());
        assertEquals(401, send("GET", "/api/v1/admin/session", b -> b.header("Authorization", "Bearer " + token), null).statusCode(),
            "tokens issued for the old password die with it");
        assertEquals(401, post("/api/v1/admin/login", AdminPanelServerSecurityTest::json,
            "{\"username\":\"admin\",\"password\":\"secret\"}").statusCode());
        assertFalse(login("new-secret").isBlank());
    }

    @Test
    void repeatedFailuresLockTheClientOut() throws Exception {
        String wrongPassword = "{\"username\":\"admin\",\"password\":\"guess\"}";
        for (int attempt = 1; attempt <= 5; attempt++) {
            assertEquals(401, post("/api/v1/admin/login", AdminPanelServerSecurityTest::json, wrongPassword).statusCode());
        }
        // The 6th attempt is refused even with the right password, and says when to come back.
        HttpResponse<String> locked = post("/api/v1/admin/login", AdminPanelServerSecurityTest::json,
            "{\"username\":\"admin\",\"password\":\"secret\"}");
        assertEquals(429, locked.statusCode(), locked.body());
        assertTrue(Integer.parseInt(locked.headers().firstValue("Retry-After").orElse("0")) >= 1);
        assertTrue(locked.body().contains("retryAfterSeconds"));

        // Guessing through Basic is guessing all the same.
        assertEquals(401, send("GET", "/api/v1/admin/session", b -> b.header("Authorization", adminAuth), null).statusCode());

        // The lock is per address and expires: a short-lock server lets the same client back in.
        AdminPanelServer shortLock = newServer(new AdminPanelServer.Options(
            false, "", "", "", 1800L, 43200L, 100, 2, 1L, 1L, 1L));
        try {
            shortLock.start();
            String otherBase = "http://127.0.0.1:" + shortLock.boundPort();
            String rightPassword = "{\"username\":\"admin\",\"password\":\"secret\"}";
            assertEquals(401, postTo(otherBase, wrongPassword).statusCode());
            assertEquals(401, postTo(otherBase, wrongPassword).statusCode(), "the failure that reaches the limit is still a plain refusal");
            assertEquals(429, postTo(otherBase, rightPassword).statusCode(), "locked out after two failures");
            Thread.sleep(1100L);
            assertEquals(200, postTo(otherBase, rightPassword).statusCode(), "the lockout expires on its own");
        } finally {
            shortLock.stop();
        }
    }

    @Test
    void crossSiteStateChangesAreRefused() throws Exception {
        // A page on another site that makes the browser post with cached credentials.
        HttpResponse<String> foreignOrigin = post("/api/v1/admin/logout", b -> b
            .header("Content-Type", "application/json")
            .header("Origin", "https://evil.example")
            .header("Authorization", adminAuth), "{}");
        assertEquals(403, foreignOrigin.statusCode(), foreignOrigin.body());
        assertEquals(403, send("DELETE", "/api/v1/blacklist/clientId/x", b -> b
            .header("Sec-Fetch-Site", "cross-site")
            .header("Authorization", adminAuth), null).statusCode());

        // Form bodies are the other thing a cross-site page can send without a preflight.
        HttpResponse<String> form = post("/api/v1/admin/logout", b -> b
            .header("Content-Type", "application/x-www-form-urlencoded")
            .header("Authorization", adminAuth), "x=1");
        assertEquals(403, form.statusCode(), form.body());
        assertEquals(403, post("/api/v1/admin/logout", b -> b
            .header("Content-Type", "text/plain")
            .header("Authorization", adminAuth), "{}").statusCode());

        // The console itself: same origin, JSON.
        HttpResponse<String> own = post("/api/v1/admin/logout", b -> b
            .header("Content-Type", "application/json")
            .header("Origin", base)
            .header("Authorization", adminAuth), "{}");
        assertEquals(200, own.statusCode(), own.body());
        assertEquals(200, post("/api/v1/admin/logout", b -> b
            .header("Content-Type", "application/json")
            .header("Sec-Fetch-Site", "same-origin")
            .header("Authorization", adminAuth), "{}").statusCode());

        // Reads are not state changes.
        assertEquals(200, send("GET", "/api/v1/admin/session", b -> b
            .header("Origin", "https://evil.example")
            .header("Authorization", adminAuth), null).statusCode());
    }

    @Test
    void staticAssetsCannotEscapeTheAssetRoot() throws Exception {
        HttpResponse<String> traversal = send("GET", "/admin/%2e%2e/config/admin.yaml", b -> b, null);
        assertEquals(404, traversal.statusCode(), traversal.body());
        assertFalse(traversal.body().contains("password"), traversal.body());
        assertEquals(404, send("GET", "/admin/js/..%2f..%2f..%2fconfig%2fadmin.yaml", b -> b, null).statusCode());

        // Legitimate navigation (including a folded inner path) still works.
        HttpResponse<String> index = send("GET", "/admin/", b -> b, null);
        assertEquals(200, index.statusCode());
        assertTrue(index.body().toLowerCase().contains("<html"), index.body());
        HttpResponse<String> folded = send("GET", "/admin/js/..%2findex.html", b -> b, null);
        assertEquals(200, folded.statusCode(), folded.body());
    }

    @Test
    void consolePortSpeaksTlsWhenConfigured() throws Exception {
        SelfSignedCertificate certificate = new SelfSignedCertificate();
        AdminPanelServer tlsServer = newServer(new AdminPanelServer.Options(
            true,
            certificate.certificate().getAbsolutePath(),
            certificate.privateKey().getAbsolutePath(),
            "",
            1800L, 43200L, 100, 5, 60L, 30L, 600L
        ));
        try {
            tlsServer.start();
            assertEquals(200, httpsGet(tlsServer.boundPort(), "/healthz").statusCode(), "the console answers over TLS");
            assertEquals(404, httpsGet(tlsServer.boundPort(), "/admin/%2e%2e/config/admin.yaml").statusCode());
        } finally {
            tlsServer.stop();
            certificate.delete();
        }
    }

    /** A response standing in for {@code HttpsURLConnection} (status code, body). */
    private record TlsResponse(int statusCode, String body) {
    }

    /** Self-signed test certificate: trust anything and skip the name check. */
    private static TlsResponse httpsGet(int port, String path) throws Exception {
        SSLContext trustAll = SSLContext.getInstance("TLS");
        trustAll.init(null, new TrustManager[]{new X509TrustManager() {
            @Override
            public X509Certificate[] getAcceptedIssuers() {
                return new X509Certificate[0];
            }

            @Override
            public void checkClientTrusted(X509Certificate[] chain, String authType) {
            }

            @Override
            public void checkServerTrusted(X509Certificate[] chain, String authType) {
            }
        }}, null);
        HttpsURLConnection connection = (HttpsURLConnection) new URL("https://127.0.0.1:" + port + path).openConnection();
        connection.setSSLSocketFactory(trustAll.getSocketFactory());
        connection.setHostnameVerifier((hostname, session) -> true);
        connection.setConnectTimeout(5000);
        connection.setReadTimeout(5000);
        int status = connection.getResponseCode();
        try (InputStream stream = status >= 400 ? connection.getErrorStream() : connection.getInputStream()) {
            String body = stream == null ? "" : new String(stream.readAllBytes(), StandardCharsets.UTF_8);
            return new TlsResponse(status, body);
        } finally {
            connection.disconnect();
        }
    }

    private String login(String password) throws Exception {
        HttpResponse<String> login = post("/api/v1/admin/login", AdminPanelServerSecurityTest::json,
            "{\"username\":\"admin\",\"password\":\"" + password + "\"}");
        assertEquals(200, login.statusCode(), login.body());
        return JSON.readTree(login.body()).path("token").asText();
    }

    private HttpResponse<String> postTo(String otherBase, String body) throws Exception {
        return http.send(HttpRequest.newBuilder(URI.create(otherBase + "/api/v1/admin/login"))
            .header("Content-Type", "application/json")
            .POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString());
    }

    private static HttpRequest.Builder json(HttpRequest.Builder builder) {
        return builder.header("Content-Type", "application/json");
    }

    private HttpResponse<String> post(String path, UnaryOperator<HttpRequest.Builder> customize, String body)
        throws Exception {
        return send("POST", path, customize, body);
    }

    private HttpResponse<String> send(String method, String path, UnaryOperator<HttpRequest.Builder> customize, String body)
        throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path));
        builder = "GET".equals(method)
            ? builder.GET()
            : builder.method(method, HttpRequest.BodyPublishers.ofString(body == null ? "" : body));
        return http.send(customize.apply(builder).build(), HttpResponse.BodyHandlers.ofString());
    }
}
