package com.neu.acceleration.controller;
import org.junit.Test;
import java.util.Arrays;
import static org.junit.Assert.*;
public class MrttProbeTest {
    static class Clock implements GroupedPathScheduler.NanoClock {
        long now = 1;
        public long nanoTime() { return now; }
        void ms(long n) { now += n * 1_000_000L; }
    }
    @Test public void idleHighLatencyPathRecoversWithoutBusinessPackets() {
        Clock c = new Clock(); GroupedPathScheduler s = new GroupedPathScheduler(c);
        probe(s,c,(byte)1,30); probe(s,c,(byte)2,200);
        assertEquals(1,s.minimumRtt(Arrays.asList((byte)1,(byte)2)));
        c.ms(1000); probe(s,c,(byte)2,10);
        assertEquals(2,s.minimumRtt(Arrays.asList((byte)1,(byte)2)));
    }
    @Test public void probesAreBoundedAndRetryAfterTimeout() {
        Clock c = new Clock(); GroupedPathScheduler s = new GroupedPathScheduler(c);
        int id = s.nextProbe((byte)1); s.probeSent((byte)1,id);
        assertEquals(0,s.nextProbe((byte)1));
        assertTrue(s.nextProbe((byte)2)>0);
        c.ms(1000); assertEquals(0,s.nextProbe((byte)1));
        c.ms(2000); int retry = s.nextProbe((byte)1);
        assertTrue(retry>id); assertFalse(s.probeReply((byte)1,id));
    }
    @Test public void queuedWrongDuplicateAndOldSessionRepliesAreIgnored() {
        Clock c = new Clock(); GroupedPathScheduler s = new GroupedPathScheduler(c);
        int id = s.nextProbe((byte)1); c.ms(20);
        assertFalse(s.probeReply((byte)1,id));
        s.probeSent((byte)1,id); c.ms(20);
        assertFalse(s.probeReply((byte)2,id));
        assertTrue(s.probeReply((byte)1,id));
        assertFalse(s.probeReply((byte)1,id));
        s.reset(); int fresh = s.nextProbe((byte)1);
        assertTrue(fresh!=id); s.probeSent((byte)1,fresh); c.ms(10);
        assertFalse(s.probeReply((byte)1,id));
        assertTrue(s.probeReply((byte)1,fresh));
    }
    static void probe(GroupedPathScheduler s,Clock c,byte path,long ms) {
        int id=s.nextProbe(path); assertTrue(id>0); s.probeSent(path,id);
        c.ms(ms); assertTrue(s.probeReply(path,id));
    }
}
