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

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.Comparator;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Opaque bearer tokens of console logins, kept in memory only (a restart logs everybody out).
 *
 * <p>The browser stores the token instead of the admin password and presents it in the
 * {@code Authorization: Bearer} header, so nothing a page can send automatically (cookies) carries
 * admin rights and cross-site requests cannot ride on a session. Tokens are random 256-bit values;
 * only their SHA-256 is kept as the map key.</p>
 *
 * @author liucaiwen
 */
public final class AdminSessionStore {
    private final long idleTimeoutMs;
    private final long absoluteTimeoutMs;
    private final int maxSessions;
    private final ConcurrentMap<String, Session> sessions = new ConcurrentHashMap<>();

    public AdminSessionStore(long idleTimeoutSeconds, long absoluteTimeoutSeconds, int maxSessions) {
        this.idleTimeoutMs = Math.max(1L, idleTimeoutSeconds) * 1000L;
        this.absoluteTimeoutMs = Math.max(this.idleTimeoutMs / 1000L, absoluteTimeoutSeconds) * 1000L;
        this.maxSessions = Math.max(1, maxSessions);
    }

    public record Session(String token, String username, String role, long createdAtMs, long expiresAtMs) {
    }

    /** Opens a session for an authenticated principal. */
    public Session open(String username, String role) {
        long now = System.currentTimeMillis();
        evictExpired(now);
        if (sessions.size() >= maxSessions) {
            // Drop the session that expires first; the limit protects memory, not policy.
            sessions.values().stream()
                .min(Comparator.comparingLong(Session::expiresAtMs).thenComparingLong(Session::createdAtMs))
                .map(Session::token)
                .ifPresent(this::revoke);
        }
        String token = AdminAuthRuntime.randomToken();
        Session session = new Session(token, username, role, now, now + idleTimeoutMs);
        sessions.put(keyOf(token), session);
        return session;
    }

    /** The session of a presented token, slid forward, or null when unknown or expired. */
    public Session resolve(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String key = keyOf(token);
        Session session = sessions.get(key);
        if (session == null) {
            return null;
        }
        long now = System.currentTimeMillis();
        long absoluteDeadline = session.createdAtMs() + absoluteTimeoutMs;
        if (now >= session.expiresAtMs() || now >= absoluteDeadline) {
            sessions.remove(key, session);
            return null;
        }
        Session slid = new Session(session.token(), session.username(), session.role(), session.createdAtMs(),
            Math.min(now + idleTimeoutMs, absoluteDeadline));
        sessions.replace(key, session, slid);
        return slid;
    }

    public void revoke(String token) {
        if (token != null && !token.isBlank()) {
            sessions.remove(keyOf(token));
        }
    }

    /** Ends every session (password change: tokens issued for the old password die). */
    public void revokeAll() {
        sessions.clear();
    }

    public int size() {
        evictExpired(System.currentTimeMillis());
        return sessions.size();
    }

    private void evictExpired(long now) {
        sessions.values().removeIf(session -> now >= session.expiresAtMs()
            || now >= session.createdAtMs() + absoluteTimeoutMs);
    }

    private static String keyOf(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(digest.length * 2);
            for (byte b : digest) {
                hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException("SHA-256 unavailable", impossible);
        }
    }
}
