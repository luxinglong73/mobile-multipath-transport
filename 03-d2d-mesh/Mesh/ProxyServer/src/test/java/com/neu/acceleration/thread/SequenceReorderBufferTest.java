package com.neu.acceleration.thread;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class SequenceReorderBufferTest {
    @Test
    public void releasesContiguousPacketsAndThenBufferedGap() {
        SequenceReorderBuffer<String> buffer = new SequenceReorderBuffer<>(8, 120);

        assertEquals(list("one"), buffer.offer(1, "one", 0));
        assertTrue(buffer.offer(3, "three", 10).isEmpty());
        assertEquals(list("two", "three"), buffer.offer(2, "two", 20));
        assertTrue(buffer.offer(2, "duplicate", 30).isEmpty());
    }

    @Test
    public void skipsMissingSequenceAfterTimeout() {
        SequenceReorderBuffer<String> buffer = new SequenceReorderBuffer<>(8, 120);
        buffer.offer(1, "one", 0);
        buffer.offer(3, "three", 10);

        assertTrue(buffer.flushExpired(129).isEmpty());
        assertEquals(list("three"), buffer.flushExpired(130));
        assertFalse(buffer.hasGap());
    }

    @Test
    public void windowPressureSkipsGapWithoutGrowingUnbounded() {
        SequenceReorderBuffer<String> buffer = new SequenceReorderBuffer<>(2, 120);
        buffer.offer(1, "one", 0);

        assertTrue(buffer.offer(3, "three", 1).isEmpty());
        assertEquals(list("three", "four"), buffer.offer(4, "four", 2));
        assertTrue(buffer.size() <= 2);
    }

    private List<String> list(String... values) {
        return java.util.Arrays.asList(values);
    }
}
