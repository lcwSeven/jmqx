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
