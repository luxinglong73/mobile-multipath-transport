package com.neu.acceleration.eta;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EtaV2SequenceReorderBufferTest {
    @Test
    public void holdsOutOfOrderPacketAndReportsGapAge() {
        EtaV2SequenceReorderBuffer<String> buffer =
                new EtaV2SequenceReorderBuffer<>(2048, 300);
        assertTrue(buffer.offer(1, "one", 0).isAccepted());
        assertEquals(Arrays.asList(), buffer.offer(3, "three", 10).getReady());
        assertTrue(buffer.hasGap());
        assertEquals(0L, buffer.oldestGapWaitMs(10));
        assertEquals(100L, buffer.oldestGapWaitMs(110));
        assertEquals(2, buffer.nextExpectedSequence());
        assertEquals(1, buffer.size());
    }

    @Test
    public void skipsGapOnlyAfterV2Timeout() {
        EtaV2SequenceReorderBuffer<String> buffer =
                new EtaV2SequenceReorderBuffer<>(2048, 300);
        buffer.offer(1, "one", 0);
        buffer.offer(3, "three", 10);
        assertTrue(buffer.flushExpired(309).isEmpty());
        assertEquals(Arrays.asList("three"), buffer.flushExpired(310));
        assertFalse(buffer.hasGap());
        assertEquals(4, buffer.nextExpectedSequence());
    }
}
