package com.jmqx.broker.core;

import io.netty.buffer.ByteBuf;
import io.netty.buffer.ByteBufUtil;
import io.netty.buffer.Unpooled;
import io.netty.util.ReferenceCountUtil;

import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Reference-counted publish payload wrapper that avoids eager heap copies on the QoS0 hot path.
 *
 * <p>Callers on the inbound publish path retain a slice of the incoming Netty {@link ByteBuf}
 * and lazily materialize a heap {@code byte[]} only when a cold path (retained persistence,
 * bridge sink, QoS1/2 inflight store, or remote cluster dispatch) actually requires one.</p>
 */
public final class RoutablePayload {
    private static final byte[] EMPTY_BYTES = new byte[0];

    private final ByteBuf buffer;
    private final AtomicBoolean released = new AtomicBoolean(false);
    private volatile byte[] cachedBytes;

    private RoutablePayload(ByteBuf buffer, byte[] cachedBytes) {
        this.buffer = buffer == null ? Unpooled.EMPTY_BUFFER : buffer;
        this.cachedBytes = cachedBytes;
    }

    /**
     * Creates an owning payload backed by {@code source.retainedSlice()}.
     */
    public static RoutablePayload retainSlice(ByteBuf source) {
        if (source == null || !source.isReadable()) {
            return new RoutablePayload(Unpooled.EMPTY_BUFFER, EMPTY_BYTES);
        }
        return new RoutablePayload(source.retainedSlice(), null);
    }

    /**
     * Creates a payload backed by an existing heap byte array (no copy).
     */
    public static RoutablePayload fromBytes(byte[] bytes) {
        if (bytes == null || bytes.length == 0) {
            return new RoutablePayload(Unpooled.EMPTY_BUFFER, EMPTY_BYTES);
        }
        return new RoutablePayload(Unpooled.wrappedBuffer(bytes), bytes);
    }

    /**
     * Non-advancing view of the underlying buffer for zero-copy encoding.
     */
    public ByteBuf buffer() {
        return buffer;
    }

    /**
     * Returns a retained slice suitable for handing ownership to a Netty outbound message.
     */
    public ByteBuf retainedSlice() {
        if (!buffer.isReadable()) {
            return Unpooled.EMPTY_BUFFER;
        }
        return buffer.retainedSlice();
    }

    public int readableBytes() {
        return buffer.readableBytes();
    }

    /**
     * Lazily materializes the payload into a heap {@code byte[]} without advancing {@code readerIndex}.
     */
    public byte[] toBytes() {
        byte[] existing = cachedBytes;
        if (existing != null) {
            return existing;
        }
        synchronized (this) {
            existing = cachedBytes;
            if (existing != null) {
                return existing;
            }
            byte[] materialized = buffer.isReadable()
                ? ByteBufUtil.getBytes(buffer, buffer.readerIndex(), buffer.readableBytes(), true)
                : EMPTY_BYTES;
            cachedBytes = materialized;
            return materialized;
        }
    }

    /**
     * Idempotently releases the underlying {@link ByteBuf}.
     */
    public void release() {
        if (released.compareAndSet(false, true)) {
            ReferenceCountUtil.safeRelease(buffer);
        }
    }
}
