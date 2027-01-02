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

package com.jmqx.auth;

import com.jmqx.acl.AclAction;
import com.jmqx.acl.AclDecision;
import com.jmqx.acl.AclProperties;
import com.jmqx.acl.AclRequest;
import com.jmqx.acl.HttpAclAuthorizer;
import com.jmqx.protocol.AuthDecision;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class HttpAuthAndAclProviderTest {
    private HttpServer server;
    private String baseUrl;
    private final AtomicReference<String> lastBody = new AtomicReference<>("");
    private final AtomicReference<String> lastMethod = new AtomicReference<>("");
    private final AtomicReference<String> lastHeader = new AtomicReference<>("");
    private final AtomicInteger responseStatus = new AtomicInteger(200);
    private final AtomicReference<String> responseBody = new AtomicReference<>("{\"allow\":true}");

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/check", exchange -> {
            lastMethod.set(exchange.getRequestMethod());
            lastHeader.set(exchange.getRequestHeaders().getFirst("X-Tenant"));
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] bytes = responseBody.get().getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "application/json");
            exchange.sendResponseHeaders(responseStatus.get(), bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
        baseUrl = "http://127.0.0.1:" + server.getAddress().getPort();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop(0);
        }
    }

    @Test
    void shouldAuthenticateOverHttpWithTemplatesMethodsHeadersAndRateLimit() {
        AuthProperties props = new AuthProperties();
        props.setHttpUrl(baseUrl + "/check");
        props.setHttpMethod("POST");
        props.setHttpHeaders("X-Tenant: iot-a");
        props.setHttpBodyTemplate("{\"c\":\"${clientId}\",\"u\":\"${username}\",\"p\":\"${password}\"}");
        props.setHttpConnectTimeoutMs(1000);
        props.setHttpRequestTimeoutMs(1000);

        HttpAuthProvider provider = new HttpAuthProvider(props);
        try {
            responseBody.set("{\"allow\":true}");
            assertEquals(AuthDecision.ALLOW, provider.authenticateResult(new AuthRequest("c\"1", "u1", "pw")).decision());
            assertEquals("POST", lastMethod.get());
            assertEquals("iot-a", lastHeader.get());
            assertTrue(lastBody.get().contains("\"c\":\"c\\\"1\""));
            assertTrue(lastBody.get().contains("\"u\":\"u1\""));
            assertTrue(lastBody.get().contains("\"p\":\"pw\""));

            responseBody.set("{\"not_found\":true}");
            assertEquals(AuthDecision.NOT_FOUND, provider.authenticateResult(new AuthRequest("c1", "u1", "pw")).decision());

            responseBody.set("{\"allow\":false}");
            assertEquals(AuthDecision.DENY, provider.authenticateResult(new AuthRequest("c1", "u1", "pw")).decision());

            responseStatus.set(500);
            responseBody.set("internal error");
            assertEquals(AuthDecision.DENY, provider.authenticateResult(new AuthRequest("c1", "u1", "pw")).decision());
        } finally {
            provider.close();
        }

        // Verify PUT and GET method support
        responseStatus.set(200);
        responseBody.set("allow");
        props.setHttpMethod("PUT");
        HttpAuthProvider putProvider = new HttpAuthProvider(props);
        try {
            assertEquals(AuthDecision.ALLOW, putProvider.authenticateResult(new AuthRequest("c1", "u1", "pw")).decision());
            assertEquals("PUT", lastMethod.get());
        } finally {
            putProvider.close();
        }
        props.setHttpMethod("GET");
        HttpAuthProvider getProvider = new HttpAuthProvider(props);
        try {
            assertEquals(AuthDecision.ALLOW, getProvider.authenticateResult(new AuthRequest("c1", "u1", "pw")).decision());
            assertEquals("GET", lastMethod.get());
        } finally {
            getProvider.close();
        }

        // Verify rate limiting rejects burst beyond 1 permit/sec
        props.setHttpMethod("POST");
        props.setHttpRateLimitPerSecond(1);
        HttpAuthProvider limited = new HttpAuthProvider(props);
        try {
            assertEquals(AuthDecision.ALLOW, limited.authenticateResult(new AuthRequest("c1", "u1", "pw")).decision());
            assertEquals(AuthDecision.DENY, limited.authenticateResult(new AuthRequest("c1", "u1", "pw")).decision());
        } finally {
            limited.close();
        }

        // Verify unreachable endpoint fails closed (DENY)
        int deadPort = server.getAddress().getPort();
        server.stop(0);
        server = null;
        AuthProperties deadProps = new AuthProperties();
        deadProps.setHttpUrl("http://127.0.0.1:" + deadPort + "/check");
        deadProps.setHttpConnectTimeoutMs(300);
        deadProps.setHttpRequestTimeoutMs(300);
        HttpAuthProvider deadProvider = new HttpAuthProvider(deadProps);
        try {
            assertEquals(AuthDecision.DENY, deadProvider.authenticateResult(new AuthRequest("c1", "u1", "pw")).decision());
        } finally {
            deadProvider.close();
        }
    }

    @Test
    void shouldAuthorizeAclOverHttpAndFailToNotFoundOnUnknownOrError() {
        AclProperties props = new AclProperties();
        props.setHttpUrl(baseUrl + "/check");
        props.setHttpTimeoutMs(1000);
        HttpAclAuthorizer authorizer = new HttpAclAuthorizer(props);

        responseBody.set("{\"allow\":true}");
        assertEquals(AclDecision.ALLOW, authorizer.authorize(new AclRequest("c1", "u1", "sensors/a", AclAction.PUBLISH)));
        String compactBody = lastBody.get().replaceAll("\\s+", "");
        assertTrue(compactBody.contains("\"topic\":\"sensors/a\""));
        assertTrue(compactBody.contains("\"action\":\"publish\""));

        responseBody.set("{\"allow\":false}");
        assertEquals(AclDecision.DENY, authorizer.authorize(new AclRequest("c1", "u1", "sensors/a", AclAction.SUBSCRIBE)));

        responseBody.set("deny");
        assertEquals(AclDecision.DENY, authorizer.authorize(new AclRequest("c1", "u1", "sensors/a", AclAction.PUBLISH)));

        responseBody.set("{\"unknown\":1}");
        assertEquals(AclDecision.NOT_FOUND, authorizer.authorize(new AclRequest("c1", "u1", "sensors/a", AclAction.PUBLISH)));

        int deadPort = server.getAddress().getPort();
        server.stop(0);
        server = null;
        AclProperties deadProps = new AclProperties();
        deadProps.setHttpUrl("http://127.0.0.1:" + deadPort + "/check");
        deadProps.setHttpTimeoutMs(300);
        HttpAclAuthorizer deadAuthorizer = new HttpAclAuthorizer(deadProps);
        assertEquals(AclDecision.NOT_FOUND, deadAuthorizer.authorize(new AclRequest("c1", "u1", "sensors/a", AclAction.PUBLISH)));
    }
}
