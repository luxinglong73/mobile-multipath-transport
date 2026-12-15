package com.neu.acceleration.bitmap;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;

public class BitmapAckBatcherTest {
    @Test
    public void flushesAfterFiveNewPackets() {
        AtomicInteger flushes = new AtomicInteger();
        BitmapAckState state = new BitmapAckState();
        BitmapAckBatcher batcher = new BitmapAckBatcher(state,
                (ackState, target, first, echo) -> flushes.incrementAndGet());
        BitmapAckBatcher.AckTarget target = new BitmapAckBatcher.AckTarget(
                null, null, (byte) 2, 1, 99);
        for (int i = 1; i <= 5; i++) {
            state.accept(i, false);
            batcher.onPacket(true, false, target, i);
        }
        assertEquals(1, flushes.get());
        batcher.reset();
    }

    @Test
    public void flushesAPartialBatchAfterTheDelay() throws Exception {
        AtomicInteger flushes = new AtomicInteger();
        BitmapAckState state = new BitmapAckState();
        BitmapAckBatcher batcher = new BitmapAckBatcher(state,
                (ackState, target, first, echo) -> flushes.incrementAndGet());
        BitmapAckBatcher.AckTarget target = new BitmapAckBatcher.AckTarget(
                null, null, (byte) 2, 1, 99);
        state.accept(1, false);
        batcher.onPacket(true, false, target, System.nanoTime());
        Thread.sleep(BitmapAckBatcher.MAX_DELAY_MS + 30L);
        assertEquals(1, flushes.get());
        batcher.reset();
    }
}
