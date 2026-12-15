package com.neu.acceleration.controller;

import com.neu.entities.HonHdr;
import com.neu.entities.MyClientSocket;
import org.junit.Before;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class UplinkGroupedStrategiesTest {
    private UplinkScheduler scheduler;
    @Before public void setup() {
        scheduler = UplinkScheduler.getInstance(); scheduler.reset();
        MyClientSocket.isWifiReady = true; MyClientSocket.isLteReady = true;
        scheduler.setD2dMultiEnabled(true);
    }
    @After public void cleanup() {
        scheduler.reset(); MyClientSocket.isWifiReady = false; MyClientSocket.isLteReady = false;
    }
    @Test public void roundRobinSendsWholeGroupsOnEveryAvailablePath() {
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.ROUND_ROBIN);
        byte[] expected = {HonHdr.PATH_WIFI,HonHdr.PATH_LTE,HonHdr.PATH_D2D_1,HonHdr.PATH_D2D_2,HonHdr.PATH_WIFI};
        for (int group=0; group<expected.length; group++) {
            for (int i=0;i<32;i++) {
                assertEquals(expected[group], scheduler.getScheduledPath(1500));
                assertEquals(group,scheduler.getGroupId());
            }
        }
    }
    @Test public void pureBorrowRoundRobinIgnoresBacklogAndLocalLinks() {
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.ROUND_ROBIN);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);
        scheduler.d2dPkgSendCount=1000;
        for (int i=0;i<32;i++) assertEquals(HonHdr.PATH_D2D_1,scheduler.getScheduledPath());
        assertEquals(HonHdr.PATH_D2D_2,scheduler.getScheduledPath());
    }
    @Test public void disappearingLaneFailsOverInsideGroup() {
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.ROUND_ROBIN);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);
        assertEquals(HonHdr.PATH_D2D_1,scheduler.getScheduledPath());
        scheduler.setD2dEnabled(false);
        assertEquals(HonHdr.PATH_D2D_2,scheduler.getScheduledPath());
        assertEquals(0,scheduler.getGroupId());
    }
    @Test public void mrttWarmupKeepsEachPathForAGroupAndObeysMode() {
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.MRTT);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);
        for (int i=0;i<32;i++) assertEquals(HonHdr.PATH_D2D_1,scheduler.getScheduledPath());
        for (int i=0;i<32;i++) assertEquals(HonHdr.PATH_D2D_2,scheduler.getScheduledPath());
        scheduler.setMode(UplinkScheduler.Mode.D2D_ONLY);
        for(int i=0;i<32;i++) assertEquals(HonHdr.PATH_D2D_1,scheduler.getScheduledPath());
    }
    @Test public void mrttUsesProxyFeedbackButChangesOnlyAtGroupBoundary() {
        final long[] now = {1_000_000L};
        scheduler = new UplinkScheduler(new GroupedPathScheduler(() -> now[0]));
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.MRTT);
        MyClientSocket.isWifiReady = false;
        scheduler.setD2dMultiEnabled(true);
        byte[] paths = {HonHdr.PATH_LTE,HonHdr.PATH_D2D_1,HonHdr.PATH_D2D_2};
        long[] delays = {100,20,50};
        for (int j=0;j<paths.length;j++) {
            for(int i=0;i<32;i++) assertEquals(paths[j],scheduler.getScheduledPath());
            scheduler.recordPacketQueued(paths[j],j+1,1000);
            scheduler.recordPacketSent(paths[j],j+1,1000);
            now[0] += delays[j]*1_000_000L;
            scheduler.handleAck(paths[j],j+1);
        }
        assertEquals(HonHdr.PATH_D2D_1,scheduler.getScheduledPath());
        scheduler.recordPacketQueued(HonHdr.PATH_D2D_1,4,1000);
        scheduler.recordPacketSent(HonHdr.PATH_D2D_1,4,1000);
        now[0]+=1_000_000_000L;
        scheduler.handleAck(HonHdr.PATH_D2D_1,4);
        for(int i=1;i<32;i++) assertEquals(HonHdr.PATH_D2D_1,scheduler.getScheduledPath());
        assertEquals(HonHdr.PATH_D2D_2,scheduler.getScheduledPath());
    }
    @Test public void probesRespectModeAndDoNotAdvanceBusinessGroupsOrCounts() {
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.MRTT);
        scheduler.setMode(UplinkScheduler.Mode.D2D_MULTI_ONLY);
        java.util.List<com.neu.entities.HonData> probes = scheduler.createMrttProbes(77);
        assertEquals(2, probes.size());
        for (com.neu.entities.HonData probe : probes) {
            assertTrue(probe.getHdr().isMrttProbe());
            assertTrue(HonHdr.isD2dPath(probe.getHdr().getPathNum()));
            assertEquals(0, probe.getHdr().getDataSeq());
        }
        assertEquals(0,scheduler.d2dPkgSendCount);
        assertEquals(0,scheduler.d2dPkgRecvCount.get());
        assertEquals(HonHdr.PATH_D2D_1,scheduler.getScheduledPath());
        assertEquals(0,scheduler.getGroupId());
        scheduler.setAlgorithm(UplinkScheduler.Algorithm.ROUND_ROBIN);
        assertTrue(scheduler.createMrttProbes(77).isEmpty());
    }
}
