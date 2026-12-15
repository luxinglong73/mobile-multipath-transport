package com.neu.acceleration.eta;

import java.nio.ByteBuffer;

/**
 * Codec for the ETA V2 delivery feedback payload.
 *
 * <p>The payload is deliberately small and fixed width so that it can be
 * parsed by old Java/Android clients without a schema negotiation:</p>
 * <pre>
 *   int nextExpectedSeq
 *   int reorderQueueLength
 *   int oldestGapWaitMs
 * </pre>
 */
public final class EtaV2AckCodec {
    public static final int PAYLOAD_BYTES = 12;

    private EtaV2AckCodec() {
    }

    public static byte[] encode(int nextExpectedSeq, int reorderQueueLength,
                                int oldestGapWaitMs) {
        ByteBuffer buffer = ByteBuffer.allocate(PAYLOAD_BYTES);
        buffer.putInt(nextExpectedSeq);
        buffer.putInt(Math.max(0, reorderQueueLength));
        buffer.putInt(Math.max(0, oldestGapWaitMs));
        return buffer.array();
    }

    public static Feedback decode(byte[] payload) {
        if (payload == null || payload.length != PAYLOAD_BYTES) {
            throw new IllegalArgumentException("ETA V2 feedback must be 12 bytes");
        }
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        return new Feedback(buffer.getInt(), buffer.getInt(), buffer.getInt());
    }

    public static final class Feedback {
        public final int nextExpectedSeq;
        public final int reorderQueueLength;
        public final int oldestGapWaitMs;

        public Feedback(int nextExpectedSeq, int reorderQueueLength, int oldestGapWaitMs) {
            this.nextExpectedSeq = nextExpectedSeq;
            this.reorderQueueLength = reorderQueueLength;
            this.oldestGapWaitMs = oldestGapWaitMs;
        }
    }
}
