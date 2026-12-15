package com.neu.acceleration;

import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.entities.HonHdr;
import com.neu.entities.MyClientSocket;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UplinkSchedulerD2dMultiTest {
    @Test
    public void legacyD2dMultiKeepsEachLaneForThirtyTwoPackets() {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.reset();
        scheduler.setD2dMultiEnabled(true);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);

        for (int i = 0; i < 32; i++) {
            assertEquals(HonHdr.PATH_D2D_1, scheduler.getScheduledPath(1_000));
        }
        assertEquals(HonHdr.PATH_D2D_2, scheduler.getScheduledPath(1_000));

        scheduler.reset();
    }

    @Test
    public void legacyD2dMultiAvoidsLaneOverBacklogThreshold() {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.reset();
        scheduler.setD2dMultiEnabled(true);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);

        scheduler.d2dPkgSendCount = 200;
        scheduler.d2dPkgRecvCount.set(0);
        scheduler.d2d2PkgSendCount = 10;
        scheduler.d2d2PkgRecvCount.set(10);

        assertEquals(HonHdr.PATH_D2D_2, scheduler.getScheduledPath(1_000));

        scheduler.reset();
    }

    @Test
    public void etaD2dMultiUsesBothLanesInsideOneWindow() {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.reset();
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.ETA_WINDOW);
        scheduler.setD2dMultiEnabled(true);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);

        boolean sawD2d1 = false;
        boolean sawD2d2 = false;
        for (int i = 0; i < 8; i++) {
            byte path = scheduler.getScheduledPath(1_000);
            assertTrue(path == HonHdr.PATH_D2D_1 || path == HonHdr.PATH_D2D_2);
            sawD2d1 |= path == HonHdr.PATH_D2D_1;
            sawD2d2 |= path == HonHdr.PATH_D2D_2;
        }
        assertTrue(sawD2d1);
        assertTrue(sawD2d2);

        scheduler.reset();
    }

    @Test
    public void etaD2dMultiUsesByteBacklog() {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.reset();
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.ETA_WINDOW);
        scheduler.setD2dMultiEnabled(true);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);
        scheduler.recordPacketQueued(HonHdr.PATH_D2D_1, 100, 100_000);

        assertEquals(HonHdr.PATH_D2D_2, scheduler.getScheduledPath(1_000));

        scheduler.reset();
    }

    @Test
    public void autoAggregateUsesLteAndBothD2dLanesByEtaVirtualBacklog() {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.reset();
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.ETA_WINDOW);
        MyClientSocket.isWifiReady = false;
        MyClientSocket.isLteReady = true;
        scheduler.setD2dMultiEnabled(true);
        scheduler.setMode(UplinkScheduler.Mode.AUTO);

        boolean sawLte = false;
        boolean sawD2d1 = false;
        boolean sawD2d2 = false;
        for (int i = 0; i < 96; i++) {
            byte path = scheduler.getScheduledPath();
            scheduler.incrementSendCount(path);
            sawLte |= path == HonHdr.PATH_LTE;
            sawD2d1 |= path == HonHdr.PATH_D2D_1;
            sawD2d2 |= path == HonHdr.PATH_D2D_2;
        }

        assertTrue(sawLte);
        assertTrue(sawD2d1);
        assertTrue(sawD2d2);
        scheduler.reset();
        MyClientSocket.isLteReady = false;
    }

    @Test
    public void legacyAutoKeepsChosenPathUntilNextGroup() {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.reset();
        MyClientSocket.isWifiReady = false;
        MyClientSocket.isLteReady = true;
        scheduler.setD2dMultiEnabled(true);
        scheduler.setMode(UplinkScheduler.Mode.AUTO);

        assertEquals(HonHdr.PATH_LTE, scheduler.getScheduledPath());
        scheduler.ltePkgSendCount = 1_000;
        for (int i = 1; i < 32; i++) {
            assertEquals(HonHdr.PATH_LTE, scheduler.getScheduledPath());
        }
        assertEquals(HonHdr.PATH_D2D_1, scheduler.getScheduledPath());

        scheduler.reset();
        MyClientSocket.isLteReady = false;
    }

    @Test
    public void multiOnlyUsesSurvivingLaneWithoutRenumbering() {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.reset();
        scheduler.setLaneAvailable(HonHdr.PATH_D2D_1, false);
        scheduler.setLaneAvailable(HonHdr.PATH_D2D_2, true);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);

        for (int i = 0; i < 64; i++) {
            assertEquals(HonHdr.PATH_D2D_2, scheduler.getScheduledPath());
        }

        scheduler.reset();
    }

}
