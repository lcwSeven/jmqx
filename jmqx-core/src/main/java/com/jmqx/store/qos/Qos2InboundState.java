package com.jmqx.store.qos;

/**
 * QoS 2 inbound state:
 * WAIT_PUBREL indicates PUBLISH was received and PUBREC sent, awaiting PUBREL from the client;
 * COMPLETED indicates delivery is complete, and duplicate PUBREL only requires resending PUBCOMP.
 *
 * @author liucaiwen
 * @date 2026/4/15
 */
public enum Qos2InboundState {
    WAIT_PUBREL((byte) 0),
    COMPLETED((byte) 1);

    private final byte code;

    Qos2InboundState(byte code) {
        this.code = code;
    }

    public byte code() {
        return code;
    }

    public static Qos2InboundState fromCode(byte code) {
        for (Qos2InboundState value : values()) {
            if (value.code == code) {
                return value;
            }
        }
        return WAIT_PUBREL;
    }
}
