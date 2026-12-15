package com.neu.acceleration.controller;

import org.junit.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.Assert.*;

public class GroupedPathSchedulerTest {
    private static final List<Byte> PATHS = Arrays.asList((byte) 1, (byte) 2, (byte) 4);
    private static final class Clock implements GroupedPathScheduler.NanoClock {
        long now = 1_000_000L;
        public long nanoTime() { return now; }
        void ms(long ms) { now += ms * 1_000_000L; }
    }
    @Test public void roundRobinSkipsMissingPathWithoutLosingCursor() {
        GroupedPathScheduler s = new GroupedPathScheduler();
        assertEquals(1, s.roundRobin(PATHS));
        assertEquals(2, s.roundRobin(PATHS));
        assertEquals(4, s.roundRobin(Arrays.asList((byte) 1, (byte) 4)));
        assertEquals(1, s.roundRobin(PATHS));
        s.reset();
        assertEquals(1, s.roundRobin(PATHS));
    }
    @Test public void warmupMeasuresEveryCandidateBeforeComparingRtt() {
        Clock c = new Clock(); GroupedPathScheduler s = new GroupedPathScheduler(c);
        assertEquals(1, s.minimumRtt(PATHS));
        sample(s,c,(byte)1,1,5);
        assertEquals(2, s.minimumRtt(PATHS));
        sample(s,c,(byte)2,2,50);
        assertEquals(4, s.minimumRtt(PATHS));
        sample(s,c,(byte)4,3,10);
        assertEquals(1, s.minimumRtt(PATHS));
    }
    @Test public void measurementExcludesQueueWaitAndSmoothsLaterSamples() {
        Clock c = new Clock(); GroupedPathScheduler s = new GroupedPathScheduler(c);
        s.onQueued((byte)1,1); c.ms(1000); s.onSent((byte)1,1);
        c.ms(20); s.onAck((byte)1,1);
        assertEquals(20, s.rttMs((byte)1), .001);
        sample(s,c,(byte)1,2,100);
        assertEquals(30, s.rttMs((byte)1), .001);
    }
    @Test public void wrongDuplicateFailedAndExpiredAcksCannotChangeRtt() {
        Clock c = new Clock(); GroupedPathScheduler s = new GroupedPathScheduler(c);
        s.onQueued((byte)1,1); s.onSent((byte)1,1); c.ms(20);
        s.onAck((byte)2,1); assertTrue(Double.isNaN(s.rttMs((byte)2)));
        s.onAck((byte)1,1); c.ms(10); s.onAck((byte)1,1);
        assertEquals(20, s.rttMs((byte)1), .001);
        s.onQueued((byte)2,2); s.onFailed((byte)2,2); c.ms(10); s.onAck((byte)2,2);
        assertTrue(Double.isNaN(s.rttMs((byte)2)));
        s.onQueued((byte)2,3); c.ms(10_001); s.onAck((byte)2,3);
        assertTrue(Double.isNaN(s.rttMs((byte)2)));
    }
    @Test public void equalRttIsStableAndResetStartsSamplingAgain() {
        Clock c = new Clock(); GroupedPathScheduler s = new GroupedPathScheduler(c);
        for (byte path : PATHS) sample(s,c,path,path,20);
        assertEquals(1, s.minimumRtt(PATHS));
        s.reset(); assertTrue(Double.isNaN(s.rttMs((byte)1)));
        assertEquals(1, s.minimumRtt(PATHS));
    }
    @Test public void uiMethodsMapToMatchingSessionAlgorithms() {
        for (ExperimentMethodManager.Method method : ExperimentMethodManager.Method.values()) {
            assertEquals(method.name(), ExperimentMethodManager.algorithm(method).name());
            assertFalse(ExperimentMethodManager.label(method).isEmpty());
        }
    }
    private static void sample(GroupedPathScheduler s, Clock c, byte path, int seq, long ms) {
        s.onQueued(path,seq); s.onSent(path,seq); c.ms(ms); s.onAck(path,seq);
    }
}
