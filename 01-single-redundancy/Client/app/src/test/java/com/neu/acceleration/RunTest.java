package com.neu.acceleration;

import com.neu.acceleration.debug.DelayCount;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class RunTest {
    @Test
    public void smallSampleKeepsAllDelays() {
        DelayCount delays = new DelayCount();
        for (int value : new int[]{3, 6, 89, 47, 27}) {
            delays.add(value);
        }
        assertEquals(5, delays.getCount());
        assertEquals(34.4, delays.getAvg(), 1e-9);
        assertEquals(3.0, delays.getMin(), 1e-9);
    }
}
