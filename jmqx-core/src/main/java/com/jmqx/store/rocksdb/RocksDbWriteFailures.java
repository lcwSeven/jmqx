package com.jmqx.store.rocksdb;

import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * Process-wide count of failed RocksDB writes. The stores log each failure and carry on (an acknowledged
 * publish is not un-acknowledged), so without a counter a dying disk only shows up as log noise; this is
 * exported as the {@code jmqx.storage.rocksdb.write_failures} gauge.
 *
 * @author liucaiwen
 */
public final class RocksDbWriteFailures {
    private static final Logger LOG = Logger.getLogger(RocksDbWriteFailures.class.getName());
    private static final AtomicLong LAST_LOGGED = new AtomicLong();

    /** Total number of failed writes since start. */
    public static final AtomicLong COUNT = new AtomicLong();

    private RocksDbWriteFailures() {
    }

    public static long count() {
        return COUNT.get();
    }

    /** Counts the failure and reports it at SEVERE on the first occurrence and then on every 100th. */
    public static void record(String store, String operation, Throwable cause) {
        long total = COUNT.incrementAndGet();
        long previous = LAST_LOGGED.get();
        if ((total == 1L || total - previous >= 100L) && LAST_LOGGED.compareAndSet(previous, total)) {
            LOG.log(Level.SEVERE, "[STORAGE][ROCKSDB] write failed store=" + store + ", operation=" + operation
                + ", failuresSoFar=" + total + " (acknowledged data may not be durable)", cause);
        }
    }
}
