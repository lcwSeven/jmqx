package com.jmqx.rule.sink;

import com.jmqx.rule.RuleActionEvent;
import com.jmqx.rule.RuleEvalContext;
import okhttp3.MediaType;
import okhttp3.OkHttpClient;
import okhttp3.Request;
import okhttp3.RequestBody;
import okhttp3.Response;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Map;

/**
 * Webhook batched HTTP sink (reuses the OkHttpClient connection pool and asynchronously posts batched JSON arrays in isolation).
 */
public final class WebhookRuleSink extends AbstractBatchedRuleSink {
    private static final MediaType JSON = MediaType.get("application/json; charset=utf-8");

    private final String url;
    private final Map<String, String> headers;
    private final OkHttpClient client;

    public WebhookRuleSink(String id, String url, Map<String, String> headers, int timeoutMs) {
        this(id, url, headers, timeoutMs, DEFAULT_QUEUE_CAPACITY, DEFAULT_MAX_BATCH_SIZE, DEFAULT_MAX_LINGER_MS);
    }

    public WebhookRuleSink(
        String id,
        String url,
        Map<String, String> headers,
        int timeoutMs,
        int queueCapacity,
        int maxBatchSize,
        long maxLingerMs
    ) {
        super(id, "webhook", queueCapacity, maxBatchSize, maxLingerMs, DEFAULT_MAX_RETRIES);
        this.url = url;
        this.headers = headers == null ? Map.of() : Map.copyOf(headers);
        Duration timeout = Duration.ofMillis(Math.max(200, timeoutMs));
        this.client = new OkHttpClient.Builder()
            .connectTimeout(timeout)
            .readTimeout(timeout)
            .writeTimeout(timeout)
            .build();
    }

    @Override
    protected void writeBatch(List<RuleActionEvent> batch) throws Exception {
        if (url == null || url.isBlank()) {
            return;
        }
        byte[] json = RuleEvalContext.OBJECT_MAPPER.writeValueAsBytes(batch);
        Request.Builder builder = new Request.Builder()
            .url(url)
            .post(RequestBody.create(json, JSON));
        headers.forEach(builder::header);
        try (Response response = client.newCall(builder.build()).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("webhook returned HTTP " + response.code());
            }
        }
    }

    @Override
    public void close() {
        super.close();
        client.dispatcher().executorService().shutdown();
        client.connectionPool().evictAll();
    }
}
