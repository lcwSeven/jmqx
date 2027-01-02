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

package com.jmqx.protocol;

/**
 * Client blacklist.
 *
 * @author liucaiwen
 * @since 2026-04-13
 */
public interface ClientBlacklist {

    String TYPE_CLIENT_ID = "clientId";
    String TYPE_IP = "ip";

    ClientBlacklist NOOP = new ClientBlacklist() {
    };

    default boolean isBlocked(String clientId, String clientIp) {
        return false;
    }

    default void upsert(String type, String value) {
    }

    default void remove(String type, String value) {
    }
}
