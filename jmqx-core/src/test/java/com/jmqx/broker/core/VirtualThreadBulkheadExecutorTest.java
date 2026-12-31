package com.jmqx.broker.core;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class VirtualThreadBulkheadExecutorTest {

    @Test
    void shouldExecuteOnVirtualThreadsAndEnforceBulkheadLimit() throws Exception {
        try (VirtualThreadBulkheadExecutor executor = new VirtualThreadBulkheadExecutor("test-vt", 2, 1, 30L)) {
            AtomicBoolean ranOnVirtualThread = new AtomicBoolean(false);
            String result = executor.submitAsync(() -> {
                ranOnVirtualThread.set(Thread.currentThread().isVirtual());
                return CompletableFuture.completedFuture("ok");
            }).get(3, TimeUnit.SECONDS);

            assertEquals("ok", result);
            assertTrue(ranOnVirtualThread.get());
            assertEquals(1L, executor.completedCount());

            CompletableFuture<String> gate = new CompletableFuture<>();
            List<CompletableFuture<String>> futures = new ArrayList<>();
            // 2 active + 1 waiter + 2 excess (rejected immediately)
            for (int i = 0; i < 5; i++) {
                futures.add(executor.submitAsync(() -> gate));
            }
            Thread.sleep(80L);
            assertTrue(executor.rejectedCount() >= 2L);
            gate.complete("done");
            for (CompletableFuture<String> f : futures) {
                try {
                    f.get(3, TimeUnit.SECONDS);
                } catch (Exception ex) {
                    assertTrue(ex.getCause() instanceof RejectedExecutionException);
                }
            }
        }
    }
}
