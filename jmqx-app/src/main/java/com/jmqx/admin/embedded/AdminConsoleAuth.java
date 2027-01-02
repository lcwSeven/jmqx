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

import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpsExchange;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * Authentication layer of the console API: session tokens issued by the login endpoint, HTTP Basic for
 * scripts and reporters, the shared reporting token for {@code /api/v1/internal/*}, the failed-login
 * lockout and the cross-site request guard. {@link AdminPanelServer} asks it for a principal and
 * never looks at the {@code Authorization} header itself.
 *
 * @author liucaiwen
 */
final class AdminConsoleAuth {
    /** Result of a login attempt: HTTP status, JSON body, the lockout to advertise (if any) and the account name. */
    record LoginAttempt(int status, String json, long retryAfterSeconds, String username) {
        boolean lockedOut() {
            return retryAfterSeconds > 0L;
        }

        static LoginAttempt refused(int status, String json) {
            return new LoginAttempt(status, json, 0L, null);
        }
    }

    private final AdminAuthRuntime adminAuthRuntime;
    private final Supplier<String> internalToken;
    private volatile AdminSessionStore sessionStore;
    private volatile LoginThrottle loginThrottle;

    AdminConsoleAuth(AdminAuthRuntime adminAuthRuntime, Supplier<String> internalToken, AdminPanelServer.Options options) {
        this.adminAuthRuntime = adminAuthRuntime == null ? new AdminAuthRuntime(null) : adminAuthRuntime;
        this.internalToken = internalToken;
        configure(options);
    }

    void configure(AdminPanelServer.Options options) {
        AdminPanelServer.Options normalized = options == null ? AdminPanelServer.Options.defaults() : options.normalize();
        this.sessionStore = new AdminSessionStore(normalized.sessionIdleTimeoutSeconds(),
                normalized.sessionAbsoluteTimeoutSeconds(), normalized.sessionMaxSessions());
        this.loginThrottle = new LoginThrottle(normalized.loginMaxFailures(), normalized.loginWindowSeconds(),
                normalized.loginBaseLockSeconds(), normalized.loginMaxLockSeconds());
    }

    boolean isAuthRequired() {
        return adminAuthRuntime.isAuthRequired();
    }

    /** Seconds until the client may try to log in again; 0 when it is not locked out. */
    long retryAfterSeconds(String clientKey) {
        return loginThrottle.retryAfterSeconds(clientKey);
    }

    /**
     * The caller's principal from the {@code Authorization} header: a session token, or Basic
     * credentials (subject to the same lockout as interactive logins). Null when none applies.
     */
    AdminPrincipal authenticate(HttpExchange exchange, String clientKey) {
        if (!isAuthRequired()) {
            return new AdminPrincipal("anonymous", "super_admin", null);
        }
        String authorization = exchange.getRequestHeaders().getFirst("Authorization");
        if (authorization == null) {
            return null;
        }
        if (authorization.regionMatches(true, 0, "Bearer ", 0, 7)) {
            AdminSessionStore.Session session = sessionStore.resolve(authorization.substring(7).trim());
            return session == null ? null : new AdminPrincipal(session.username(), session.role(), session.token());
        }
        if (!authorization.regionMatches(true, 0, "Basic ", 0, 6)) {
            return null;
        }
        String encoded = authorization.substring(6).trim();
        if (encoded.isBlank()) {
            return null;
        }
        // Guessing through Basic is guessing all the same: a locked-out client is refused before the check.
        if (loginThrottle.retryAfterSeconds(clientKey) > 0L) {
            return null;
        }
        try {
            String decoded = new String(Base64.getDecoder().decode(encoded), StandardCharsets.UTF_8);
            int split = decoded.indexOf(':');
            if (split < 0) {
                return null;
            }
            String username = decoded.substring(0, split);
            String password = decoded.substring(split + 1);
            if (adminAuthRuntime.matches(username, password)) {
                return new AdminPrincipal(username, adminAuthRuntime.current().role(), null);
            }
            loginThrottle.recordFailure(clientKey);
            return null;
        } catch (IllegalArgumentException ignored) {
            return null;
        }
    }

    /**
     * Authenticates a node-to-node caller of the internal reporting API by the shared token header.
     * The comparison is constant-time; a blank configured token disables this path entirely.
     */
    AdminPrincipal internalTokenPrincipal(HttpExchange exchange) {
        String expected = internalToken.get();
        if (expected == null || expected.isBlank()) {
            return null;
        }
        String provided = exchange.getRequestHeaders().getFirst(AdminPanelServer.INTERNAL_TOKEN_HEADER);
        if (provided == null || provided.isBlank()) {
            return null;
        }
        boolean matches = MessageDigest.isEqual(
                expected.getBytes(StandardCharsets.UTF_8),
                provided.getBytes(StandardCharsets.UTF_8)
        );
        return matches ? new AdminPrincipal("internal", "super_admin", null) : null;
    }

    /** Verifies a password change's "current password"; feeds the lockout like a login does. */
    boolean verifyCurrentPassword(String username, String currentPassword, String clientKey) {
        if (loginThrottle.retryAfterSeconds(clientKey) > 0L) {
            return false;
        }
        if (!adminAuthRuntime.matches(username, currentPassword)) {
            loginThrottle.recordFailure(clientKey);
            return false;
        }
        loginThrottle.recordSuccess(clientKey);
        return true;
    }

    /** Exchanges credentials for a session token; the caller writes the result. */
    LoginAttempt login(String body, String clientKey) {
        if (!isAuthRequired()) {
            return new LoginAttempt(200, toLoginJson(sessionStore.open("anonymous", adminAuthRuntime.current().role())),
                    0L, "anonymous");
        }
        long retryAfter = loginThrottle.retryAfterSeconds(clientKey);
        if (retryAfter > 0L) {
            return lockedOut(retryAfter);
        }
        String username = trimToEmpty(AdminPanelServer.extractString(body, "username"));
        String password = AdminPanelServer.extractString(body, "password");
        if (!adminAuthRuntime.matches(username, password)) {
            loginThrottle.recordFailure(clientKey);
            return LoginAttempt.refused(401, "{\"error\":\"invalid credentials\"}");
        }
        loginThrottle.recordSuccess(clientKey);
        return new LoginAttempt(200, toLoginJson(sessionStore.open(username, adminAuthRuntime.current().role())),
                0L, username);
    }

    static LoginAttempt lockedOut(long retryAfterSeconds) {
        return new LoginAttempt(429,
            "{\"error\":\"too many failed login attempts\",\"retryAfterSeconds\":" + retryAfterSeconds + "}",
            retryAfterSeconds, null);
    }

    /** Ends the session behind a token (logout). */
    void revokeSession(String token) {
        sessionStore.revoke(token);
    }

    /** Ends every session: tokens issued for the old password die with it. */
    void revokeAllSessions() {
        sessionStore.revokeAll();
    }

    /** The session behind a principal's token (slid forward), null for Basic / internal / anonymous. */
    AdminSessionStore.Session sessionOf(AdminPrincipal principal) {
        return principal == null || principal.sessionToken() == null ? null : sessionStore.resolve(principal.sessionToken());
    }

    static String toLoginJson(AdminSessionStore.Session session) {
        return "{"
                + "\"token\":\"" + session.token() + "\","
                + "\"username\":\"" + AdminPanelServer.escape(session.username()) + "\","
                + "\"role\":\"" + AdminPanelServer.escape(session.role()) + "\","
                + "\"expiresAt\":" + session.expiresAtMs()
                + "}";
    }

    /** True when a browser would have attached credentials to this request on some other site's behalf. */
    static boolean isCrossSiteRequest(HttpExchange exchange) {
        Headers headers = exchange.getRequestHeaders();
        String fetchSite = headers.getFirst("Sec-Fetch-Site");
        if (fetchSite != null) {
            return !"same-origin".equalsIgnoreCase(fetchSite.trim()) && !"none".equalsIgnoreCase(fetchSite.trim());
        }
        String origin = headers.getFirst("Origin");
        boolean secure = exchange instanceof HttpsExchange;
        if (origin != null && !isSameOrigin(origin, headers.getFirst("Host"), secure)) {
            return true;
        }
        String contentType = headers.getFirst("Content-Type");
        if (contentType != null) {
            String lower = contentType.toLowerCase(Locale.ROOT);
            // The only body types a cross-site form can send without a CORS preflight.
            return lower.startsWith("application/x-www-form-urlencoded")
                    || lower.startsWith("multipart/form-data")
                    || lower.startsWith("text/plain");
        }
        return false;
    }

    private static boolean isSameOrigin(String origin, String hostHeader, boolean secure) {
        if (hostHeader == null || hostHeader.isBlank()) {
            return false;
        }
        try {
            URI originUri = URI.create(origin.trim());
            String originHost = originUri.getHost();
            if (originHost == null) {
                return false;
            }
            int defaultPort = "https".equalsIgnoreCase(originUri.getScheme()) ? 443 : 80;
            int originPort = originUri.getPort() >= 0 ? originUri.getPort() : defaultPort;
            String host = hostHeader.trim();
            int port = secure ? 443 : 80;
            if (host.startsWith("[")) {
                int end = host.indexOf(']');
                if (end < 0) {
                    return false;
                }
                if (end + 1 < host.length() && host.charAt(end + 1) == ':') {
                    port = Integer.parseInt(host.substring(end + 2));
                }
                host = host.substring(1, end);
            } else {
                int colon = host.lastIndexOf(':');
                if (colon >= 0) {
                    port = Integer.parseInt(host.substring(colon + 1));
                    host = host.substring(0, colon);
                }
            }
            return originHost.equalsIgnoreCase(host) && originPort == port;
        } catch (Exception malformed) {
            return false;
        }
    }

    private static String trimToEmpty(String value) {
        return value == null ? "" : value.trim();
    }
}
