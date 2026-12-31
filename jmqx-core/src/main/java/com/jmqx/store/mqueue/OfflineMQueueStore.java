package com.jmqx.store.mqueue;

import com.jmqx.session.QueuedPublish;

import java.util.List;

/**
 * Persistent MQueue store interface for offline sessions.
 */
public interface OfflineMQueueStore {
    OfflineMQueueStore NOOP = new OfflineMQueueStore() {
        @Override
        public long append(String clientId, QueuedPublish publish) {
            return 0L;
        }

        @Override
        public List<StoredQueuedPublish> loadAll(String clientId) {
            return List.of();
        }

        @Override
        public void delete(String clientId, long seq) {
        }

        @Override
        public void removeClient(String clientId) {
        }
    };

    long append(String clientId, QueuedPublish publish);

    List<StoredQueuedPublish> loadAll(String clientId);

    void delete(String clientId, long seq);

    void removeClient(String clientId);

    record StoredQueuedPublish(long seq, QueuedPublish publish) {
    }
}
