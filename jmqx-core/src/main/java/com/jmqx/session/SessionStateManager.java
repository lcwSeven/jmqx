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

package com.jmqx.session;

import com.jmqx.broker.core.BrokerTimerWheel;
import com.jmqx.store.mqueue.OfflineMQueueStore;
import io.netty.util.Timeout;

import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Unified session state manager.
 * Coordinates online/persistent offline session lifecycles, bounded MQueue, Session expiry timers, and MQTT 5.0 Will Delay timers.
 */
public final class SessionStateManager {
    private final BrokerTimerWheel timerWheel;
    private final int defaultMqueueCapacity;
    private final OfflineMessageQueue.OverflowPolicy defaultOverflowPolicy;
    private final ConcurrentMap<String, SessionState> states = new ConcurrentHashMap<>();
    private volatile OfflineMQueueStore offlineMQueueStore = OfflineMQueueStore.NOOP;

    public SessionStateManager(BrokerTimerWheel timerWheel) {
        this(timerWheel, OfflineMessageQueue.DEFAULT_MAX_CAPACITY, OfflineMessageQueue.OverflowPolicy.DROP_OLDEST, OfflineMQueueStore.NOOP);
    }

    public SessionStateManager(
            BrokerTimerWheel timerWheel,
            int defaultMqueueCapacity,
            OfflineMessageQueue.OverflowPolicy defaultOverflowPolicy
    ) {
        this(timerWheel, defaultMqueueCapacity, defaultOverflowPolicy, OfflineMQueueStore.NOOP);
    }

    public SessionStateManager(
            BrokerTimerWheel timerWheel,
            int defaultMqueueCapacity,
            OfflineMessageQueue.OverflowPolicy defaultOverflowPolicy,
            OfflineMQueueStore offlineMQueueStore
    ) {
        this.timerWheel = timerWheel;
        this.defaultMqueueCapacity = Math.max(1, defaultMqueueCapacity);
        this.defaultOverflowPolicy = defaultOverflowPolicy == null
                ? OfflineMessageQueue.OverflowPolicy.DROP_OLDEST
                : defaultOverflowPolicy;
        this.offlineMQueueStore = offlineMQueueStore == null ? OfflineMQueueStore.NOOP : offlineMQueueStore;
    }

    public void setOfflineMQueueStore(OfflineMQueueStore store) {
        this.offlineMQueueStore = store == null ? OfflineMQueueStore.NOOP : store;
    }

    public SessionState onConnect(
            String clientId,
            boolean cleanStart,
            long sessionExpiryIntervalSeconds,
            int receiveMaximum,
            int maxPacketSize
    ) {
        SessionState state = states.computeIfAbsent(clientId,
                id -> new SessionState(id, defaultMqueueCapacity, defaultOverflowPolicy));
        state.cancelAllTimers();
        if (cleanStart) {
            state.mqueue().clear();
            offlineMQueueStore.removeClient(clientId);
        } else if (state.mqueue().isEmpty() && offlineMQueueStore != OfflineMQueueStore.NOOP) {
            List<OfflineMQueueStore.StoredQueuedPublish> persisted = offlineMQueueStore.loadAll(clientId);
            for (OfflineMQueueStore.StoredQueuedPublish stored : persisted) {
                QueuedPublish restored = stored.publish().withStorageSeq(stored.seq());
                state.mqueue().enqueue(restored, evicted -> {
                    if (evicted != null && evicted.storageSeq() > 0L) {
                        offlineMQueueStore.delete(clientId, evicted.storageSeq());
                    }
                });
            }
        }
        state.setOnline(true);
        state.setSessionExpiryIntervalSeconds(sessionExpiryIntervalSeconds);
        state.setPersistent(!cleanStart || sessionExpiryIntervalSeconds > 0L);
        state.setReceiveMaximum(receiveMaximum);
        state.setMaxPacketSize(maxPacketSize);
        return state;
    }

    public void updateSessionExpiry(String clientId, long sessionExpiryIntervalSeconds) {
        SessionState state = states.get(clientId);
        if (state == null) {
            return;
        }
        state.setSessionExpiryIntervalSeconds(sessionExpiryIntervalSeconds);
        if (sessionExpiryIntervalSeconds > 0L) {
            state.setPersistent(true);
        }
    }

    /**
     * Handles connection disconnect and returns whether offline session state should be retained.
     * Per MQTT 5.0 §3.1.3.2.2, Will Delay Interval is capped at min(willDelay, sessionExpiry).
     */
    public boolean onDisconnect(
            String clientId,
            boolean hasWillToPublish,
            long willDelayIntervalSeconds,
            Runnable onWillFire,
            Runnable onSessionExpire
    ) {
        SessionState state = states.get(clientId);
        if (state == null) {
            if (hasWillToPublish && onWillFire != null) {
                onWillFire.run();
            }
            return false;
        }
        state.setOnline(false);
        state.setDisconnectedAtMs(System.currentTimeMillis());

        long sessionExpiry = state.sessionExpiryIntervalSeconds();
        boolean infiniteExpiry = sessionExpiry >= SessionState.INFINITE_SESSION_EXPIRY_SECONDS;
        boolean retainOffline = state.isPersistent() && sessionExpiry > 0L;

        // MQTT 5.0 §3.1.3.2.2: effective will delay must not exceed session expiry interval
        long effectiveWillDelay = infiniteExpiry
                ? Math.max(0L, willDelayIntervalSeconds)
                : Math.min(Math.max(0L, willDelayIntervalSeconds), Math.max(0L, sessionExpiry));

        if (hasWillToPublish && onWillFire != null) {
            if (effectiveWillDelay <= 0L || timerWheel == null) {
                onWillFire.run();
            } else {
                Timeout willTimeout = timerWheel.schedule(() -> {
                    state.cancelWillDelayTimeout();
                    if (!state.isOnline()) {
                        onWillFire.run();
                    }
                }, safeSecondsToMillis(effectiveWillDelay));
                state.setWillDelayTimeout(willTimeout);
            }
        }

        if (!retainOffline) {
            state.cancelSessionExpiryTimeout();
            state.mqueue().clear();
            offlineMQueueStore.removeClient(clientId);
            states.remove(clientId, state);
            if (onSessionExpire != null) {
                onSessionExpire.run();
            }
            return false;
        }

        if (!infiniteExpiry && timerWheel != null && onSessionExpire != null) {
            Timeout expiryTimeout = timerWheel.schedule(() -> {
                if (!state.isOnline()) {
                    state.mqueue().clear();
                    offlineMQueueStore.removeClient(clientId);
                    states.remove(clientId, state);
                    onSessionExpire.run();
                }
            }, safeSecondsToMillis(sessionExpiry));
            state.setSessionExpiryTimeout(expiryTimeout);
        }
        return true;
    }

    public SessionState get(String clientId) {
        return clientId == null ? null : states.get(clientId);
    }

    public boolean hasPersistentOfflineSession(String clientId) {
        SessionState state = states.get(clientId);
        return state != null && !state.isOnline() && state.isPersistent() && state.sessionExpiryIntervalSeconds() > 0L;
    }

    public boolean hasQueuedMessages(String clientId) {
        SessionState state = states.get(clientId);
        return state != null && !state.mqueue().isEmpty();
    }

    public int receiveMaximum(String clientId) {
        SessionState state = states.get(clientId);
        return state == null ? SessionState.DEFAULT_RECEIVE_MAXIMUM : state.receiveMaximum();
    }

    public int maxPacketSize(String clientId) {
        SessionState state = states.get(clientId);
        return state == null ? 0 : state.maxPacketSize();
    }

    public OfflineMessageQueue.EnqueueResult enqueue(String clientId, QueuedPublish publish) {
        SessionState state = states.get(clientId);
        if (state == null || publish == null) {
            return OfflineMessageQueue.EnqueueResult.DROPPED_NEWEST;
        }
        if (publish.isExpired(System.currentTimeMillis())) {
            return OfflineMessageQueue.EnqueueResult.DROPPED_NEWEST;
        }
        OfflineMQueueStore store = this.offlineMQueueStore;
        QueuedPublish toEnqueue = publish;
        if (store != OfflineMQueueStore.NOOP) {
            long seq = store.append(clientId, publish);
            if (seq > 0L) {
                toEnqueue = publish.withStorageSeq(seq);
            }
        }
        OfflineMessageQueue.EnqueueResult result = state.mqueue().enqueue(toEnqueue, evicted -> {
            if (evicted != null && evicted.storageSeq() > 0L) {
                store.delete(clientId, evicted.storageSeq());
            }
        });
        if ((result == OfflineMessageQueue.EnqueueResult.DROPPED_NEWEST
                || result == OfflineMessageQueue.EnqueueResult.OVERFLOW_DISCONNECT)
                && toEnqueue.storageSeq() > 0L) {
            store.delete(clientId, toEnqueue.storageSeq());
        }
        return result;
    }

    public QueuedPublish pollQueued(String clientId) {
        SessionState state = states.get(clientId);
        if (state == null) {
            return null;
        }
        OfflineMQueueStore store = this.offlineMQueueStore;
        QueuedPublish item = state.mqueue().pollValid(System.currentTimeMillis(), expired -> {
            if (expired != null && expired.storageSeq() > 0L) {
                store.delete(clientId, expired.storageSeq());
            }
        });
        if (item != null && item.storageSeq() > 0L) {
            store.delete(clientId, item.storageSeq());
        }
        return item;
    }

    /**
     * Like {@link #pollQueued(String)} but leaves the persisted copy of the returned message in place;
     * the caller deletes it via {@link #deleteQueued(String, long)} once the message is known to be
     * durable elsewhere (e.g. persisted as inflight). Expired messages are still dropped right away.
     */
    public QueuedPublish pollQueuedDeferred(String clientId) {
        SessionState state = states.get(clientId);
        if (state == null) {
            return null;
        }
        OfflineMQueueStore store = this.offlineMQueueStore;
        return state.mqueue().pollValid(System.currentTimeMillis(), expired -> {
            if (expired != null && expired.storageSeq() > 0L) {
                store.delete(clientId, expired.storageSeq());
            }
        });
    }

    public void deleteQueued(String clientId, long storageSeq) {
        if (storageSeq > 0L) {
            offlineMQueueStore.delete(clientId, storageSeq);
        }
    }

    public void remove(String clientId) {
        if (clientId == null) {
            return;
        }
        SessionState removed = states.remove(clientId);
        if (removed != null) {
            removed.cancelAllTimers();
            removed.mqueue().clear();
        }
        offlineMQueueStore.removeClient(clientId);
    }

    private static long safeSecondsToMillis(long seconds) {
        if (seconds <= 0L) {
            return 0L;
        }
        long maxSeconds = Long.MAX_VALUE / 1000L;
        return seconds >= maxSeconds ? Long.MAX_VALUE : seconds * 1000L;
    }
}
