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

package com.jmqx.bridge;

import com.jmqx.spi.MessageBridgePlugin;
import com.jmqx.spi.SpiBridgeMessage;
import com.jmqx.spi.SpiMessageBridge;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.ServiceConfigurationError;
import java.util.ServiceLoader;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * @author liucaiwen
 * @date 2026/4/7
 */
public final class MessageBridgeFactory {
    private static final Logger LOG = Logger.getLogger(MessageBridgeFactory.class.getName());

    private MessageBridgeFactory() {
    }

    public static MessageBridge create(BridgeProperties properties) {
        if (properties == null || !properties.isEnabled()) {
            return MessageBridge.NOOP;
        }

        List<String> types = parseTypes(properties.getTypes());
        if (types.isEmpty()) {
            LOG.warning("[BRIDGE] enabled=true but no types configured");
            return MessageBridge.NOOP;
        }

        List<MessageBridge> delegates = new ArrayList<>();
        for (String type : types) {
            try {
                addBridgeIfSupported(delegates, type, properties);
            } catch (Exception e) {
                LOG.warning("[BRIDGE] init " + type + " failed: " + e.getMessage());
            }
        }

        if (delegates.isEmpty()) {
            return MessageBridge.NOOP;
        }

        MessageBridge delegate = delegates.size() == 1 ? delegates.get(0) : new MultiMessageBridge(delegates);
        if (!properties.isAsync()) {
            return delegate;
        }
        return new AsyncMessageBridge(
            delegate,
            properties.getAsyncQueueCapacity(),
            properties.getAsyncWorkerCount()
        );
    }

    private static void addBridgeIfSupported(List<MessageBridge> delegates, String type, BridgeProperties properties) {
        MessageBridge bridge = createBridge(type, properties);
        if (bridge != null) {
            delegates.add(bridge);
        }
    }

    private static MessageBridge createBridge(String type, BridgeProperties properties) {
        if ("kafka".equals(type)) {
            return wrapWithTopicFilter(
                new KafkaMessageBridge(properties),
                properties.getKafkaSourceTopicFilters()
            );
        }
        if ("rocketmq".equals(type)) {
            return wrapWithTopicFilter(
                new RocketMqMessageBridge(properties),
                properties.getRocketmqSourceTopicFilters()
            );
        }
        if ("mysql".equals(type)) {
            return wrapWithTopicFilter(
                new MysqlMessageBridge(properties),
                properties.getMysqlSourceTopicFilters()
            );
        }
        MessageBridge spiBridge = createFromSpi(type, properties);
        if (spiBridge != null) {
            return spiBridge;
        }
        LOG.warning("[BRIDGE] unsupported type: " + type);
        return null;
    }

    private static MessageBridge createFromSpi(String type, BridgeProperties properties) {
        ClassLoader loader = Thread.currentThread().getContextClassLoader();
        if (loader == null) {
            loader = MessageBridgeFactory.class.getClassLoader();
        }
        try {
            ServiceLoader<MessageBridgePlugin> serviceLoader = ServiceLoader.load(MessageBridgePlugin.class, loader);
            for (ServiceLoader.Provider<MessageBridgePlugin> provider : serviceLoader.stream().toList()) {
                MessageBridgePlugin plugin;
                try {
                    plugin = provider.get();
                } catch (ServiceConfigurationError | RuntimeException ex) {
                    LOG.log(Level.WARNING, "[BRIDGE][SPI] failed to instantiate plugin " + provider.type().getName(), ex);
                    continue;
                }
                if (plugin == null || plugin.type() == null) {
                    continue;
                }
                if (!type.equalsIgnoreCase(plugin.type().trim())) {
                    continue;
                }
                Map<String, String> configMap = toSpiPropertyMap(properties);
                SpiMessageBridge spiBridge = plugin.create(configMap);
                if (spiBridge == null) {
                    LOG.warning("[BRIDGE][SPI] plugin returned null bridge for type: " + type);
                    return null;
                }
                MessageBridge adapted = adaptSpiBridge(spiBridge);
                String rawFilters = configMap.getOrDefault(type + ".sourceTopicFilters", properties.getTopicFilters());
                return wrapWithTopicFilter(adapted, rawFilters);
            }
        } catch (ServiceConfigurationError ex) {
            LOG.log(Level.WARNING, "[BRIDGE][SPI] failed to scan MessageBridgePlugin providers", ex);
        }
        return null;
    }

    private static Map<String, String> toSpiPropertyMap(BridgeProperties properties) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("bridge.enabled", String.valueOf(properties.isEnabled()));
        map.put("bridge.types", properties.getTypes() == null ? "" : properties.getTypes());
        map.put("bridge.topicFilters", properties.getTopicFilters() == null ? "" : properties.getTopicFilters());
        map.put("bridge.async", String.valueOf(properties.isAsync()));
        map.put("bridge.asyncQueueCapacity", String.valueOf(properties.getAsyncQueueCapacity()));
        map.put("bridge.asyncWorkerCount", String.valueOf(properties.getAsyncWorkerCount()));
        if (properties.getCustomProperties() != null) {
            map.putAll(properties.getCustomProperties());
        }
        return map;
    }

    private static MessageBridge adaptSpiBridge(SpiMessageBridge spiBridge) {
        return new MessageBridge() {
            @Override
            public void publish(BridgeMessage message) {
                if (message == null) {
                    return;
                }
                spiBridge.publish(new SpiBridgeMessage(
                    message.clientId(),
                    message.topic(),
                    message.payload(),
                    message.qos(),
                    message.retain(),
                    message.publishedAt()
                ));
            }

            @Override
            public void close() {
                spiBridge.close();
            }
        };
    }

    private static List<String> parseTypes(String raw) {
        List<String> types = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return types;
        }
        String[] parts = raw.split(",");
        for (String part : parts) {
            if (part == null || part.isBlank()) {
                continue;
            }
            types.add(part.trim().toLowerCase(Locale.ROOT));
        }
        return types;
    }

    private static MessageBridge wrapWithTopicFilter(MessageBridge delegate, String rawFilters) {
        List<String> filters = parseRawFilters(rawFilters);
        if (filters.isEmpty()) {
            return delegate;
        }
        return new FilteredMessageBridge(delegate, filters);
    }

    private static List<String> parseRawFilters(String raw) {
        List<String> filters = new ArrayList<>();
        if (raw == null || raw.isBlank()) {
            return filters;
        }
        String[] parts = raw.split(",");
        for (String part : parts) {
            if (part == null) {
                continue;
            }
            String filter = part.trim();
            if (!filter.isBlank()) {
                filters.add(filter);
            }
        }
        return filters;
    }
}
