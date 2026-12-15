package com.neu.acceleration.controller;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class UplinkReliabilityManagerTest {
    @Test
    public void shouldUpdatePathRtoFromEchoedTimestamp() {
        TestHandler handler = new TestHandler();
        UplinkReliabilityManager manager = new UplinkReliabilityManager(handler);
        try {
            long timestamp = System.nanoTime() - TimeUnit.MILLISECONDS.toNanos(20);
            HonData packet = packet(PacketAttribute.packetType.DATAPKG, 1,
                    HonHdr.PATH_WIFI, timestamp);

            assertTrue(manager.prepareSend(packet, HonHdr.PATH_WIFI));
            manager.acknowledge(HonHdr.PATH_WIFI, 1, timestamp);

            long rtoMs = manager.getRtoMillis(HonHdr.PATH_WIFI);
            assertTrue(rtoMs >= 40);
            assertTrue(rtoMs < 100);
        } finally {
            manager.shutdownNow();
        }
    }

    @Test
    public void shouldExpireWithoutRetransmitting() throws Exception {
        TestHandler handler = new TestHandler();
        UplinkReliabilityManager manager = new UplinkReliabilityManager(handler);
        try {
            HonData packet = packet(PacketAttribute.packetType.DATAPKG, 2,
                    HonHdr.PATH_WIFI, System.nanoTime() - TimeUnit.SECONDS.toNanos(1));
            assertTrue(manager.prepareSend(packet, HonHdr.PATH_WIFI));

            assertTrue(handler.expired.await(1, TimeUnit.SECONDS));
            assertEquals(0, handler.retransmissionCount.get());
            assertEquals(1, handler.timeoutCount.get());
        } finally {
            manager.shutdownNow();
        }
    }

    @Test
    public void shouldIgnoreRetransmissionAfterAck() throws Exception {
        TestHandler handler = new TestHandler();
        UplinkReliabilityManager manager = new UplinkReliabilityManager(handler);
        try {
            long timestamp = System.nanoTime();
            HonData original = packet(PacketAttribute.packetType.DATAPKG, 3,
                    HonHdr.PATH_WIFI, timestamp);
            assertTrue(manager.prepareSend(original, HonHdr.PATH_WIFI));
            manager.acknowledge(HonHdr.PATH_WIFI, 3, timestamp);
            HonData retransmission = packet(PacketAttribute.packetType.RETRANS, 3,
                    HonHdr.PATH_LTE, System.nanoTime());

            assertFalse(manager.prepareSend(retransmission, HonHdr.PATH_LTE));
        } finally {
            manager.shutdownNow();
        }
    }

    private static HonData packet(PacketAttribute.packetType type, int seq,
                                  byte path, long timestamp) {
        HonHdr hdr = new HonHdr(type, path, 1, 1, seq, 1001);
        hdr.setTimeStamp(timestamp);
        return new HonData(hdr, new byte[]{1, 2, 3});
    }

    private static class TestHandler
            implements UplinkReliabilityManager.RetransmissionHandler {
        final CountDownLatch expired = new CountDownLatch(1);
        final AtomicInteger retransmissionCount = new AtomicInteger();
        final AtomicInteger timeoutCount = new AtomicInteger();

        @Override
        public byte selectRetransmissionPath(byte previousPath) {
            return previousPath == HonHdr.PATH_WIFI
                    ? HonHdr.PATH_LTE
                    : HonHdr.PATH_WIFI;
        }

        @Override
        public boolean enqueueRetransmission(int seq, byte[] data, byte pathNum) {
            retransmissionCount.incrementAndGet();
            return true;
        }

        @Override
        public void transmissionTimedOut(byte pathNum) {
            timeoutCount.incrementAndGet();
            expired.countDown();
        }
    }
}
