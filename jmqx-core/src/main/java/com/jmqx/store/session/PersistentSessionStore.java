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

package com.jmqx.store.session;

import com.jmqx.router.SubscriptionOptions;

import java.util.Map;
import java.util.Optional;

/**
 * Persistent offline session subscription snapshot store interface (mapped to the unified RocksDB {@code cf_session} column family).
 */
public interface PersistentSessionStore {
    PersistentSessionStore NOOP = new PersistentSessionStore() {
        @Override
        public void save(PersistedSession session) {
        }

        @Override
        public Optional<PersistedSession> load(String clientId) {
            return Optional.empty();
        }

        @Override
        public void delete(String clientId) {
        }
    };

    void save(PersistedSession session);

    Optional<PersistedSession> load(String clientId);

    void delete(String clientId);

    record PersistedSession(
            String clientId,
            long sessionExpiryIntervalSeconds,
            long expireAtMs,
            Map<String, SubscriptionOptions> subscriptions
    ) {
        public PersistedSession {
            subscriptions = subscriptions == null ? Map.of() : Map.copyOf(subscriptions);
        }

        public boolean isExpired(long nowMs) {
            return expireAtMs > 0L && nowMs >= expireAtMs;
        }
    }
}
