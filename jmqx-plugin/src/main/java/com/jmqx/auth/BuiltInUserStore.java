package com.jmqx.auth;

import java.util.Map;

/**
 * Abstraction for built-in authentication user storage.
 * Supports both the cf_builtin_auth column family of UnifiedRocksDbEngine and standalone persistent RocksDB instances.
 */
public interface BuiltInUserStore extends AutoCloseable {
    String get(String principal);

    Map<String, String> listAll();

    void put(String principal, String encodedCredential);

    void delete(String principal);

    void deleteAll();

    @Override
    default void close() {
        // default no-op
    }
}
