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

package com.jmqx.rule.sink;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.jmqx.rule.RuleActionEvent;
import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.util.List;
import java.util.Map;

/**
 * Isolated micro-batched rule engine sink backed by HikariCP and JDBC {@code PreparedStatement.addBatch()/executeBatch()}.
 */
public final class JdbcBatchedRuleSink extends AbstractBatchedRuleSink {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final DataSource dataSource;
    private final boolean ownsDataSource;
    private final String sql;
    private final List<String> paramFields;

    public JdbcBatchedRuleSink(
            String id,
            String jdbcUrl,
            String username,
            String password,
            String sql,
            List<String> paramFields,
            int maxPoolSize
    ) {
        this(
                id,
                createDataSource(id, jdbcUrl, username, password, maxPoolSize),
                true,
                sql,
                paramFields,
                DEFAULT_QUEUE_CAPACITY,
                DEFAULT_MAX_BATCH_SIZE,
                DEFAULT_MAX_LINGER_MS,
                DEFAULT_MAX_RETRIES
        );
    }

    public JdbcBatchedRuleSink(
            String id,
            DataSource dataSource,
            boolean ownsDataSource,
            String sql,
            List<String> paramFields,
            int queueCapacity,
            int maxBatchSize,
            long maxLingerMs,
            int maxRetries
    ) {
        super(id, "jdbc", queueCapacity, maxBatchSize, maxLingerMs, maxRetries);
        if (dataSource == null) {
            throw new IllegalArgumentException("jdbc dataSource must not be null");
        }
        if (sql == null || sql.isBlank()) {
            throw new IllegalArgumentException("jdbc sql must not be blank");
        }
        this.dataSource = dataSource;
        this.ownsDataSource = ownsDataSource;
        this.sql = sql.trim();
        this.paramFields = paramFields == null ? List.of() : List.copyOf(paramFields);
    }

    @Override
    protected void writeBatch(List<RuleActionEvent> batch) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            boolean previousAutoCommit = connection.getAutoCommit();
            connection.setAutoCommit(false);
            try (PreparedStatement statement = connection.prepareStatement(sql)) {
                for (RuleActionEvent event : batch) {
                    bindParameters(statement, event);
                    statement.addBatch();
                }
                statement.executeBatch();
                connection.commit();
            } catch (Exception exception) {
                try {
                    connection.rollback();
                } catch (Exception suppressed) {
                    exception.addSuppressed(suppressed);
                }
                throw exception;
            } finally {
                try {
                    connection.setAutoCommit(previousAutoCommit);
                } catch (Exception ignored) {
                }
            }
        }
    }

    private void bindParameters(PreparedStatement statement, RuleActionEvent event) throws Exception {
        Map<String, Object> data = event.data() == null ? Map.of() : event.data();
        for (int i = 0; i < paramFields.size(); i++) {
            String field = paramFields.get(i);
            Object value = switch (field) {
                case "_json" -> MAPPER.writeValueAsString(data);
                case "clientid", "clientId" -> event.clientId();
                case "topic" -> event.sourceTopic();
                case "ruleid", "ruleId" -> event.ruleId();
                default -> data.get(field);
            };
            if (value instanceof Map<?, ?> || value instanceof List<?>) {
                value = MAPPER.writeValueAsString(value);
            }
            statement.setObject(i + 1, value);
        }
    }

    @Override
    public void close() {
        super.close();
        if (ownsDataSource && dataSource instanceof AutoCloseable closeable) {
            try {
                closeable.close();
            } catch (Exception ignored) {
            }
        }
    }

    private static DataSource createDataSource(
            String id,
            String jdbcUrl,
            String username,
            String password,
            int maxPoolSize
    ) {
        if (jdbcUrl == null || jdbcUrl.isBlank()) {
            throw new IllegalArgumentException("jdbcUrl must not be blank");
        }
        HikariConfig config = new HikariConfig();
        config.setPoolName("jmqx-rule-jdbc-" + id);
        config.setJdbcUrl(jdbcUrl.trim());
        if (username != null && !username.isBlank()) {
            config.setUsername(username);
        }
        if (password != null) {
            config.setPassword(password);
        }
        config.setMaximumPoolSize(Math.max(1, maxPoolSize));
        config.setConnectionTimeout(5000L);
        return new HikariDataSource(config);
    }
}
