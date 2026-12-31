package com.jmqx.broker.protocol;

/**
 * MQTT 5.0 入站 Topic Alias 映射表（每连接独立，非线程安全，仅在连接绑定的 EventLoop 上访问）。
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
     * 绑定或解析 Topic Alias。
     *
     * @param alias MQTT 5.0 TOPIC_ALIAS 属性值（0 表示未携带）
     * @param topic PUBLISH 包内的 topicName
     * @return 解析后的有效主题名
     * @throws TopicAliasException 当 alias 越界或引用未绑定别名时抛出，携带标准 MQTT 5.0 断开原因码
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
