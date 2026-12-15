package com.neu.acceleration.eta;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class EtaV2AckCodecTest {
    @Test
    public void roundTripsBigEndianFeedback() {
        byte[] bytes = EtaV2AckCodec.encode(101, 7, 300);
        EtaV2AckCodec.Feedback feedback = EtaV2AckCodec.decode(bytes);
        assertEquals(101, feedback.nextExpectedSeq);
        assertEquals(7, feedback.reorderQueueLength);
        assertEquals(300, feedback.oldestGapWaitMs);
    }
}
