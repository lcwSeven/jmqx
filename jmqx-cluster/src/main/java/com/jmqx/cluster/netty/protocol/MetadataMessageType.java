package com.jmqx.cluster.netty.protocol;

/**
 * Metadata transport message type definitions.
 *
 * @author liucaiwen
 * @date 2026/4/9
 */
public final class MetadataMessageType {
    // Metadata request
    public static final byte SUBMIT_REQUEST = 1;
    // Metadata response
    public static final byte SUBMIT_RESPONSE = 2;
    // Subscribe request
    public static final byte SUBSCRIBE_REQUEST = 3;
    // Event request
    public static final byte EVENT = 4;
    // ACK request
    public static final byte ACK_REQUEST = 5;
    // ACK response
    public static final byte ACK_RESPONSE = 6;
    // Reset request
    public static final byte RESET = 7;
    // Batch metadata submit request
    public static final byte SUBMIT_BATCH_REQUEST = 8;

    private MetadataMessageType() {
    }
}
