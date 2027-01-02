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
