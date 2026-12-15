package com.neu.acceleration.bitmap;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;

public class BitmapSequenceReorderBufferTest {
    @Test
    public void restoresOrderWhenGapArrivesWithinHoldTime() {
        BitmapSequenceReorderBuffer<String> buffer =
                new BitmapSequenceReorderBuffer<>(8, 120);

        assertEquals(Collections.emptyList(), buffer.offer(2, "two", 0));
        assertEquals(Arrays.asList("one", "two"), buffer.offer(1, "one", 10));
    }

    @Test
    public void expiresGapAndRejectsVeryLatePacket() {
        BitmapSequenceReorderBuffer<String> buffer =
                new BitmapSequenceReorderBuffer<>(8, 120);

        assertEquals(Collections.emptyList(), buffer.offer(2, "two", 0));
        assertEquals(70, buffer.remainingWaitMs(50));
        assertEquals(Collections.singletonList("two"), buffer.flushExpired(120));
        assertEquals(Collections.emptyList(), buffer.offer(1, "late", 121));
    }

    @Test
    public void doesNotUseTheLegacyMillionPacketWrap() {
        BitmapSequenceReorderBuffer<String> buffer =
                new BitmapSequenceReorderBuffer<>(1, 0);

        assertEquals(Collections.singletonList("high"),
                buffer.offer(1_000_000, "high", 0));
    }
}
