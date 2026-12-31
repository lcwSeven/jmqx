package com.jmqx.acl;

import com.jmqx.redis.LettuceRedisClient;
import io.lettuce.core.KeyValue;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CompletableFuture;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 基于 Lettuce 多路复用长连接的 Redis ACL 授权器。
 * 将 6 条候选规则合并为单次 {@code MGET} 往返，消除串行多 RTT 与每次新建 Socket 开销。
 *
 * @author liucaiwen
 * @date 2026/4/4
 */
public class RedisAclAuthorizer implements AclAuthorizer {
    private static final Logger LOG = Logger.getLogger(RedisAclAuthorizer.class.getName());

    private final String keyPrefix;
    private final LettuceRedisClient redisClient;

    public RedisAclAuthorizer(AclProperties properties) {
        this(
                properties.getRedisKeyPrefix(),
                new LettuceRedisClient(
                        properties.getRedisHost(),
                        properties.getRedisPort(),
                        properties.getRedisPassword(),
                        properties.getRedisDb(),
                        properties.getRedisTimeoutMs()
                )
        );
    }

    public RedisAclAuthorizer(String keyPrefix, LettuceRedisClient redisClient) {
        this.keyPrefix = keyPrefix == null ? "" : keyPrefix;
        this.redisClient = redisClient;
    }

    @Override
    public AclDecision authorize(AclRequest request) {
        List<String> keys = buildKeys(request);
        try {
            return evaluateValues(redisClient.mget(keys));
        } catch (Exception e) {
            LOG.log(Level.WARNING, "Redis ACL request failed: " + e.getMessage(), e);
            return AclDecision.NOT_FOUND;
        }
    }

    @Override
    public CompletableFuture<AclDecision> authorizeAsync(AclRequest request) {
        List<String> keys = buildKeys(request);
        return redisClient.mgetAsync(keys)
                .thenApply(RedisAclAuthorizer::evaluateValues)
                .exceptionally(e -> {
                    LOG.log(Level.WARNING, "Redis async ACL request failed: " + e.getMessage(), e);
                    return AclDecision.NOT_FOUND;
                });
    }

    @Override
    public void close() {
        redisClient.close();
    }

    private static AclDecision evaluateValues(List<KeyValue<String, String>> values) {
        if (values == null || values.isEmpty()) {
            return AclDecision.NOT_FOUND;
        }
        for (KeyValue<String, String> kv : values) {
            if (kv == null || !kv.hasValue()) {
                continue;
            }
            String normalized = kv.getValue().trim().toLowerCase(Locale.ROOT);
            if ("allow".equals(normalized) || "true".equals(normalized) || "1".equals(normalized)) {
                return AclDecision.ALLOW;
            }
            if ("deny".equals(normalized) || "false".equals(normalized) || "0".equals(normalized)) {
                return AclDecision.DENY;
            }
        }
        return AclDecision.NOT_FOUND;
    }

    private List<String> buildKeys(AclRequest request) {
        String action = request.getAction().name().toLowerCase(Locale.ROOT);
        String username = safe(request.getUsername());
        String topic = safe(request.getTopic());
        List<String> keys = new ArrayList<>(6);
        keys.add(keyPrefix + ":" + action + ":" + username + ":" + topic);
        keys.add(keyPrefix + ":" + action + ":" + username + ":*");
        keys.add(keyPrefix + ":" + action + ":*:" + topic);
        keys.add(keyPrefix + ":" + action + ":*:*");
        keys.add(keyPrefix + ":*:" + username + ":" + topic);
        keys.add(keyPrefix + ":*:*:*");
        return keys;
    }

    private static String safe(String value) {
        return value == null || value.isBlank() ? "anonymous" : value;
    }
}
