package com.jmqx.auth;

import java.util.Map;

/**
 * 内置认证用户存储抽象。
 * 允许同时适配 UnifiedRocksDbEngine 的 cf_builtin_auth 列族与独立持久化 RocksDB 实例。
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
