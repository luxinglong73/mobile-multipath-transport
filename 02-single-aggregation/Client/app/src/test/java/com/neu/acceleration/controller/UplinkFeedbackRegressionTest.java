package com.neu.acceleration.controller;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.MyClientSocket;
import com.neu.entities.PacketAttribute;
import org.junit.Test;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class UplinkFeedbackRegressionTest {
    @Test
    public void lostAckReleasesReservationWithoutRetransmitting() throws Exception {
        Handler handler = new Handler();
        UplinkReliabilityManager manager = new UplinkReliabilityManager(handler);
        try {
            manager.prepareSend(packet(PacketAttribute.packetType.DATAPKG, 8,
                    System.nanoTime() - TimeUnit.SECONDS.toNanos(1)), HonHdr.PATH_LTE);
            assertTrue("expired reservation was leaked", handler.expired.await(1, TimeUnit.SECONDS));
            assertEquals(1, handler.expirations.get());
            assertEquals(0, handler.retransmissions.get());
        } finally {
            manager.shutdownNow();
        }
    }

    @Test
    public void wrongTimestampAckDoesNotCancelCurrentPacket() throws Exception {
        Handler handler = new Handler();
        UplinkReliabilityManager manager = new UplinkReliabilityManager(handler);
        try {
            long timestamp = System.nanoTime();
            manager.prepareSend(packet(PacketAttribute.packetType.DATAPKG, 9, timestamp), HonHdr.PATH_LTE);
            manager.acknowledge(HonHdr.PATH_LTE, 9, timestamp - 1);
            assertTrue("stale ACK consumed the current packet", handler.expired.await(2, TimeUnit.SECONDS));
            assertEquals(1, handler.expirations.get());
        } finally {
            manager.shutdownNow();
        }
    }

    @Test
    public void wrapMarkerAlsoReleasesReservationWhenAckIsLost() throws Exception {
        Handler handler = new Handler();
        UplinkReliabilityManager manager = new UplinkReliabilityManager(handler);
        try {
            manager.prepareSend(packet(PacketAttribute.packetType.NAKPKG, 0,
                    System.nanoTime() - TimeUnit.SECONDS.toNanos(1)), HonHdr.PATH_LTE);
            assertTrue("wrap-marker reservation was leaked", handler.expired.await(1, TimeUnit.SECONDS));
            assertEquals(1, handler.expirations.get());
        } finally {
            manager.shutdownNow();
        }
    }

    @Test
    public void duplicateAckCannotAcknowledgeAnotherOutstandingPacket() {
        Uplink uplink = Uplink.getInstance();
        uplink.stop();
        uplink.beginSession();
        MyClientSocket.isLteReady = true;
        MyClientSocket.isWifiReady = false;
        try {
            long timestamp = System.nanoTime();
            assertEquals(HonHdr.PATH_LTE, uplink.selectPath());
            uplink.prepareSend(packet(PacketAttribute.packetType.DATAPKG, 100, timestamp), HonHdr.PATH_LTE);
            assertEquals(HonHdr.PATH_LTE, uplink.selectPath());
            uplink.prepareSend(packet(PacketAttribute.packetType.DATAPKG, 101, timestamp + 1), HonHdr.PATH_LTE);
            uplink.acknowledge(HonHdr.PATH_LTE, 100, timestamp);
            uplink.acknowledge(HonHdr.PATH_LTE, 100, timestamp);
            assertEquals(1, uplink.getLteInFlight());
            uplink.acknowledge(HonHdr.PATH_LTE, 101, timestamp + 1);
            assertEquals(0, uplink.getLteInFlight());
        } finally {
            uplink.stop();
            MyClientSocket.isLteReady = false;
        }
    }

    private static HonData packet(PacketAttribute.packetType type, int seq, long timestamp) {
        HonHdr hdr = new HonHdr(type, HonHdr.PATH_LTE, 1, 1, seq, Uplink.getInstance().getConnSeq());
        hdr.setTimeStamp(timestamp);
        return new HonData(hdr, new byte[]{1, 2, 3});
    }

    private static class Handler implements UplinkReliabilityManager.RetransmissionHandler {
        final CountDownLatch expired = new CountDownLatch(1);
        final AtomicInteger expirations = new AtomicInteger();
        final AtomicInteger retransmissions = new AtomicInteger();

        public byte selectRetransmissionPath(byte previousPath) { return HonHdr.PATH_WIFI; }
        public boolean enqueueRetransmission(int seq, byte[] data, byte pathNum) {
            retransmissions.incrementAndGet();
            return true;
        }
        public void transmissionTimedOut(byte pathNum) {
            expirations.incrementAndGet();
            expired.countDown();
        }
    }
}
