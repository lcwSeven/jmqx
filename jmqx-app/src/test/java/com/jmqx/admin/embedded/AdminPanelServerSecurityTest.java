package com.jmqx.admin.embedded;

import com.jmqx.router.LocalSubscriptionRegistry;
import com.jmqx.session.LocalSessionRegistry;
import com.jmqx.transport.ConnectionMetrics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Every admin API, including the node-to-node reporting endpoints under {@code /api/v1/internal/},
 * requires a principal, and request bodies are bounded.
 */
class AdminPanelServerSecurityTest {
    private static final String INTERNAL_TOKEN = "cluster-secret-token";
    private static final int MAX_BODY_BYTES = 64 * 1024;

    private AdminPanelServer server;
    private String base;
    private String adminAuth;
    private final HttpClient http = HttpClient.newHttpClient();

    @BeforeEach
    void startServer() {
        AdminAuthRuntime authRuntime = new AdminAuthRuntime(new AdminAuthRuntime.Config("admin", "secret", "super_admin"));
        server = new AdminPanelServer(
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
        server.setInternalToken(INTERNAL_TOKEN);
        server.setMaxRequestBodyBytes(MAX_BODY_BYTES);
        server.start();
        base = "http://127.0.0.1:" + server.boundPort();
        adminAuth = "Basic " + Base64.getEncoder().encodeToString("admin:secret".getBytes(StandardCharsets.UTF_8));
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

    private HttpResponse<String> post(String path, java.util.function.UnaryOperator<HttpRequest.Builder> customize, String body)
        throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base + path))
            .POST(HttpRequest.BodyPublishers.ofString(body));
        return http.send(customize.apply(builder).build(), HttpResponse.BodyHandlers.ofString());
    }
}
