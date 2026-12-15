package com.neu.acceleration.controller;

import com.neu.entities.HonHdr;

import org.junit.Test;

import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EtaWindowPathSchedulerTest {

    @Test
    public void equalPathsShareOnePlanningWindow() {
        FakeClock clock = new FakeClock();
        EtaWindowPathScheduler scheduler = new EtaWindowPathScheduler(clock);
        List<Byte> paths = Arrays.asList(HonHdr.PATH_LTE, HonHdr.PATH_D2D_1);

        int lteAssignments = 0;
        int d2dAssignments = 0;
        for (int i = 0; i < EtaWindowPathScheduler.WINDOW_SIZE; i++) {
            byte selected = scheduler.selectPath(1_000, paths);
            if (selected == HonHdr.PATH_LTE) {
                lteAssignments++;
            } else if (selected == HonHdr.PATH_D2D_1) {
                d2dAssignments++;
            }
        }

        assertEquals(EtaWindowPathScheduler.WINDOW_SIZE,
                lteAssignments + d2dAssignments);
        assertTrue(Math.abs(lteAssignments - d2dAssignments) <= 1);
    }

    @Test
    public void fasterPathReceivesMoreBlocks() {
        FakeClock clock = new FakeClock();
        EtaWindowPathScheduler scheduler = new EtaWindowPathScheduler(clock);

        trainPath(scheduler, clock, HonHdr.PATH_LTE, 1, 100_000, 100);
        trainPath(scheduler, clock, HonHdr.PATH_D2D_1, 2, 10_000, 100);

        int lteAssignments = 0;
        int d2dAssignments = 0;
        List<Byte> paths = Arrays.asList(HonHdr.PATH_LTE, HonHdr.PATH_D2D_1);
        for (int i = 0; i < EtaWindowPathScheduler.WINDOW_SIZE; i++) {
            if (scheduler.selectPath(20_000, paths) == HonHdr.PATH_LTE) {
                lteAssignments++;
            } else {
                d2dAssignments++;
            }
        }

        assertTrue("higher measured rate should receive more work",
                lteAssignments > d2dAssignments);
    }

    @Test
    public void queueMovesToInflightAndProxyAckReleasesIt() {
        FakeClock clock = new FakeClock();
        EtaWindowPathScheduler scheduler = new EtaWindowPathScheduler(clock);

        scheduler.onPacketQueued(HonHdr.PATH_LTE, 7, 1_200);
        EtaWindowPathScheduler.Snapshot queued = scheduler.snapshot(HonHdr.PATH_LTE);
        assertEquals(1_200L, queued.queuedBytes);
        assertEquals(0L, queued.inflightBytes);

        scheduler.onPacketSent(HonHdr.PATH_LTE, 7, 1_200);
        EtaWindowPathScheduler.Snapshot sent = scheduler.snapshot(HonHdr.PATH_LTE);
        assertEquals(0L, sent.queuedBytes);
        assertEquals(1_200L, sent.inflightBytes);

        clock.advanceMs(80);
        scheduler.onEndToEndAck(HonHdr.PATH_LTE, 7);
        EtaWindowPathScheduler.Snapshot acked = scheduler.snapshot(HonHdr.PATH_LTE);
        assertEquals(0L, acked.queuedBytes);
        assertEquals(0L, acked.inflightBytes);
        assertEquals(1L, acked.ackCount);
        assertEquals(80.0, acked.rttMs, 0.001);
    }

    @Test
    public void resetClearsAllPlanningAndTransportState() {
        FakeClock clock = new FakeClock();
        EtaWindowPathScheduler scheduler = new EtaWindowPathScheduler(clock);
        scheduler.selectPath(1_000, Arrays.asList(HonHdr.PATH_LTE));
        scheduler.onPacketQueued(HonHdr.PATH_LTE, 9, 1_000);

        scheduler.reset();

        EtaWindowPathScheduler.Snapshot reset = scheduler.snapshot(HonHdr.PATH_LTE);
        assertEquals(0L, reset.queuedBytes);
        assertEquals(0L, reset.inflightBytes);
        assertEquals(0L, reset.assignmentCount);
        assertEquals(EtaWindowPathScheduler.DEFAULT_RATE_BYTES_PER_SECOND,
                reset.rateBytesPerSecond, 0.001);
        assertEquals(EtaWindowPathScheduler.DEFAULT_RTT_MS, reset.rttMs, 0.001);
    }

    private static void trainPath(EtaWindowPathScheduler scheduler, FakeClock clock,
                                  byte path, int sequence, int bytes, long elapsedMs) {
        scheduler.onPacketQueued(path, sequence, bytes);
        scheduler.onPacketSent(path, sequence, bytes);
        clock.advanceMs(elapsedMs);
        scheduler.onEndToEndAck(path, sequence);
    }

    private static final class FakeClock implements EtaWindowPathScheduler.NanoClock {
        private long nowNs = 1L;

        @Override
        public long nanoTime() {
            return nowNs;
        }

        private void advanceMs(long milliseconds) {
            nowNs += milliseconds * 1_000_000L;
        }
    }
}
