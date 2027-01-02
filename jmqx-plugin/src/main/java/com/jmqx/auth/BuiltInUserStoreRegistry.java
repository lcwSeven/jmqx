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

import org.rocksdb.Options;
import org.rocksdb.RocksDB;
import org.rocksdb.RocksDBException;
import org.rocksdb.RocksIterator;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Registry for built-in database user stores.
 * Maintains long-lived handles and an in-memory read-through cache to eliminate the severe overhead of repeatedly opening and closing RocksDB per authentication request.
 */
public final class BuiltInUserStoreRegistry {
    static {
        RocksDB.loadLibrary();
    }

    private static final Logger LOG = Logger.getLogger(BuiltInUserStoreRegistry.class.getName());
    private static final ConcurrentMap<String, BuiltInUserStore> STORES = new ConcurrentHashMap<>();
    private static final ConcurrentMap<String, Boolean> OWNED_STORES = new ConcurrentHashMap<>();

    private BuiltInUserStoreRegistry() {
    }

    public static void register(String dbPath, BuiltInUserStore store) {
        if (store == null) {
            return;
        }
        String key = normalizePath(dbPath);
        BuiltInUserStore previous = STORES.put(key, store);
        Boolean owned = OWNED_STORES.remove(key);
        if (previous != null && previous != store && Boolean.TRUE.equals(owned)) {
            safeClose(previous);
        }
    }

    public static void unregister(String dbPath) {
        String key = normalizePath(dbPath);
        BuiltInUserStore removed = STORES.remove(key);
        Boolean owned = OWNED_STORES.remove(key);
        if (removed != null && Boolean.TRUE.equals(owned)) {
            safeClose(removed);
        }
    }

    public static BuiltInUserStore getOrOpen(String dbPath) {
        String key = normalizePath(dbPath);
        return STORES.computeIfAbsent(key, ignored -> {
            BuiltInUserStore opened = new StandaloneRocksDbUserStore(key);
            OWNED_STORES.put(key, Boolean.TRUE);
            return opened;
        });
    }

    public static String normalizePath(String rawPath) {
        String effective = (rawPath == null || rawPath.isBlank()) ? "data/built-in-auth-rocksdb" : rawPath.trim();
        return Path.of(effective).toAbsolutePath().normalize().toString();
    }

    private static void safeClose(BuiltInUserStore store) {
        try {
            store.close();
        } catch (Exception ignored) {
            // ignore
        }
    }

    private static final class StandaloneRocksDbUserStore implements BuiltInUserStore {
        private final Options options;
        private final RocksDB db;
        private final ConcurrentMap<String, Optional<String>> cache = new ConcurrentHashMap<>();

        private StandaloneRocksDbUserStore(String absoluteDbPath) {
            ensureParentDirectory(absoluteDbPath);
            try {
                this.options = new Options().setCreateIfMissing(true);
                this.db = RocksDB.open(this.options, absoluteDbPath);
                LOG.info(() -> "[AUTH][BUILTIN] opened persistent rocksdb path=" + absoluteDbPath);
            } catch (RocksDBException exception) {
                throw new IllegalStateException("open built-in auth rocksdb failed: " + absoluteDbPath, exception);
            }
        }

        @Override
        public String get(String principal) {
            if (principal == null || principal.isBlank()) {
                return null;
            }
            Optional<String> cached = cache.get(principal);
            if (cached != null) {
                return cached.orElse(null);
            }
            try {
                byte[] raw = db.get(principal.getBytes(StandardCharsets.UTF_8));
                String value = raw == null ? null : new String(raw, StandardCharsets.UTF_8);
                cache.put(principal, Optional.ofNullable(value));
                return value;
            } catch (RocksDBException exception) {
                LOG.log(Level.WARNING, "Read built-in auth user failed: " + principal, exception);
                return null;
            }
        }

        @Override
        public Map<String, String> listAll() {
            Map<String, String> result = new LinkedHashMap<>();
            try (RocksIterator iterator = db.newIterator()) {
                for (iterator.seekToFirst(); iterator.isValid(); iterator.next()) {
                    String key = new String(iterator.key(), StandardCharsets.UTF_8);
                    String value = new String(iterator.value(), StandardCharsets.UTF_8);
                    result.put(key, value);
                    cache.put(key, Optional.of(value));
                }
            }
            return result;
        }

        @Override
        public void put(String principal, String encodedCredential) {
            if (principal == null || principal.isBlank() || encodedCredential == null) {
                return;
            }
            String trimmed = principal.trim();
            try {
                db.put(trimmed.getBytes(StandardCharsets.UTF_8), encodedCredential.getBytes(StandardCharsets.UTF_8));
                cache.put(trimmed, Optional.of(encodedCredential));
            } catch (RocksDBException exception) {
                throw new IllegalStateException("save built-in database user failed", exception);
            }
        }

        @Override
        public void delete(String principal) {
            if (principal == null || principal.isBlank()) {
                return;
            }
            String trimmed = principal.trim();
            try {
                db.delete(trimmed.getBytes(StandardCharsets.UTF_8));
                cache.remove(trimmed);
            } catch (RocksDBException exception) {
                throw new IllegalStateException("delete built-in database user failed", exception);
            }
        }

        @Override
        public void deleteAll() {
            try (RocksIterator iterator = db.newIterator()) {
                for (iterator.seekToFirst(); iterator.isValid(); iterator.next()) {
                    db.delete(iterator.key());
                }
                cache.clear();
            } catch (RocksDBException exception) {
                throw new IllegalStateException("delete all built-in database users failed", exception);
            }
        }

        @Override
        public void close() {
            cache.clear();
            db.close();
            options.close();
        }

        private static void ensureParentDirectory(String absoluteDbPath) {
            try {
                Path parent = Path.of(absoluteDbPath).getParent();
                if (parent != null) {
                    Files.createDirectories(parent);
                }
            } catch (Exception exception) {
                throw new IllegalStateException("prepare built-in auth db dir failed: " + absoluteDbPath, exception);
            }
        }
    }
}
