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
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.Producer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.StringSerializer;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Properties;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Isolated micro-batched rule engine sink backed by Kafka Producer.
 * Supports dynamic topic templates with {@code ${topic}}, {@code ${clientid}}, and {@code ${field}}.
 */
public final class KafkaBatchedRuleSink extends AbstractBatchedRuleSink {
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final long SEND_TIMEOUT_SECONDS = 10L;

    private final Producer<String, String> producer;
    private final String topicTemplate;
    private final String keyField;

    public KafkaBatchedRuleSink(
            String id,
            String bootstrapServers,
            String topicTemplate,
            String keyField,
            String acks,
            String compressionType
    ) {
        this(
                id,
                createProducer(bootstrapServers, acks, compressionType),
                topicTemplate,
                keyField,
                DEFAULT_QUEUE_CAPACITY,
                DEFAULT_MAX_BATCH_SIZE,
                DEFAULT_MAX_LINGER_MS,
                DEFAULT_MAX_RETRIES
        );
    }

    public KafkaBatchedRuleSink(
            String id,
            Producer<String, String> producer,
            String topicTemplate,
            String keyField,
            int queueCapacity,
            int maxBatchSize,
            long maxLingerMs,
            int maxRetries
    ) {
        super(id, "kafka", queueCapacity, maxBatchSize, maxLingerMs, maxRetries);
        if (producer == null) {
            throw new IllegalArgumentException("kafka producer must not be null");
        }
        if (topicTemplate == null || topicTemplate.isBlank()) {
            throw new IllegalArgumentException("kafka topic template must not be blank");
        }
        this.producer = producer;
        this.topicTemplate = topicTemplate.trim();
        this.keyField = keyField == null || keyField.isBlank() ? null : keyField.trim();
    }

    @Override
    protected void writeBatch(List<RuleActionEvent> batch) throws Exception {
        List<Future<RecordMetadata>> futures = new ArrayList<>(batch.size());
        for (RuleActionEvent event : batch) {
            String targetTopic = RepublishRuleSink.renderTemplate(topicTemplate, event);
            if (targetTopic.isBlank()) {
                continue;
            }
            String key = resolveKey(event);
            String value = MAPPER.writeValueAsString(event.data() == null ? java.util.Map.of() : event.data());
            futures.add(producer.send(new ProducerRecord<>(targetTopic, key, value)));
        }
        producer.flush();
        for (Future<RecordMetadata> future : futures) {
            future.get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        }
    }

    private String resolveKey(RuleActionEvent event) {
        if (keyField == null) {
            return event.clientId();
        }
        return switch (keyField) {
            case "clientid", "clientId" -> event.clientId();
            case "topic" -> event.sourceTopic();
            case "ruleid", "ruleId" -> event.ruleId();
            default -> {
                Object value = event.data() == null ? null : event.data().get(keyField);
                yield value == null ? null : String.valueOf(value);
            }
        };
    }

    @Override
    public void close() {
        super.close();
        try {
            producer.close(Duration.ofSeconds(3));
        } catch (Exception ignored) {
        }
    }

    private static Producer<String, String> createProducer(
            String bootstrapServers,
            String acks,
            String compressionType
    ) {
        if (bootstrapServers == null || bootstrapServers.isBlank()) {
            throw new IllegalArgumentException("kafka bootstrapServers must not be blank");
        }
        Properties props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers.trim());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class.getName());
        props.put(ProducerConfig.ACKS_CONFIG, acks == null || acks.isBlank() ? "1" : acks.trim());
        props.put(ProducerConfig.COMPRESSION_TYPE_CONFIG,
                compressionType == null || compressionType.isBlank() ? "lz4" : compressionType.trim());
        props.put(ProducerConfig.LINGER_MS_CONFIG, "10");
        props.put(ProducerConfig.BATCH_SIZE_CONFIG, "65536");
        return new KafkaProducer<>(props);
    }
}
