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

package com.jmqx.broker.protocol;

/**
 * MQTT 5.0 inbound Topic Alias table (per-connection, not thread-safe; accessed only on the connection's EventLoop).
 */
public final class TopicAliasTable {
    public static final byte REASON_TOPIC_ALIAS_INVALID = (byte) 0x94;
    public static final byte REASON_PROTOCOL_ERROR = (byte) 0x82;

    private final int maxAliases;
    private final String[] aliasToTopic;

    public TopicAliasTable(int maxAliases) {
        this.maxAliases = Math.max(0, Math.min(maxAliases, 65535));
        this.aliasToTopic = this.maxAliases == 0 ? new String[0] : new String[this.maxAliases + 1];
    }

    public int maxAliases() {
        return maxAliases;
    }

    /**
     * Binds or resolves a Topic Alias.
     *
     * @param alias MQTT 5.0 TOPIC_ALIAS property value (0 if absent)
     * @param topic topic name in the PUBLISH packet
     * @return resolved effective topic name
     * @throws TopicAliasException if the alias is out of range or unbound, carrying the standard MQTT 5.0 disconnect reason code
     */
    public String bindOrResolve(int alias, String topic) throws TopicAliasException {
        boolean hasTopic = topic != null && !topic.isEmpty();
        if (alias == 0) {
            if (!hasTopic) {
                throw new TopicAliasException(REASON_PROTOCOL_ERROR, "empty topic without topic alias");
            }
            return topic;
        }
        if (alias < 1 || alias > maxAliases) {
            throw new TopicAliasException(
                    REASON_TOPIC_ALIAS_INVALID,
                    "topic alias out of range: " + alias + " (max=" + maxAliases + ")"
            );
        }
        if (hasTopic) {
            aliasToTopic[alias] = topic;
            return topic;
        }
        String resolved = aliasToTopic[alias];
        if (resolved == null || resolved.isEmpty()) {
            throw new TopicAliasException(
                    REASON_PROTOCOL_ERROR,
                    "topic alias not registered: " + alias
            );
        }
        return resolved;
    }

    public static final class TopicAliasException extends Exception {
        private final byte reasonCode;

        public TopicAliasException(byte reasonCode, String message) {
            super(message);
            this.reasonCode = reasonCode;
        }

        public byte reasonCode() {
            return reasonCode;
        }
    }
}
