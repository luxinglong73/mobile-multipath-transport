package com.neu.acceleration;

import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import com.neu.acceleration.controller.UplinkPathScheduler;

import org.junit.Test;

import static org.junit.Assert.*;

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * @see <a href="http://d.android.com/tools/testing">Testing documentation</a>
 */
public class ExampleUnitTest {
    @Test
    public void addition_isCorrect() {
        assertEquals(4, 2 + 2);
    }

    @Test
    public void honHeader_roundTripsIn26Bytes() {
        HonHdr header = new HonHdr(PacketAttribute.packetType.DATAPKG,
                HonHdr.PATH_WIFI, 2, 3, 4, 5);
        header.setTimeStamp(6L);

        byte[] bytes = header.toByteArray();
        HonHdr decoded = new HonHdr(bytes);

        assertEquals(26, bytes.length);
        assertEquals(6L, decoded.getTimeStamp());
        assertEquals(2, decoded.getProbeSeq());
        assertEquals(3, decoded.getPathSeq());
        assertEquals(4, decoded.getDataSeq());
        assertEquals(5, decoded.getConnSeq());
        assertEquals(PacketAttribute.packetType.DATAPKG, decoded.getType());
        assertEquals(HonHdr.PATH_WIFI, decoded.getPathNum());
    }

    @Test
    public void uplinkScheduler_choosesSmallerInFlightPathAndPrefersLteOnTie() {
        UplinkPathScheduler scheduler=new UplinkPathScheduler();

        assertEquals(HonHdr.PATH_LTE,scheduler.selectPath(true,true));
        assertEquals(HonHdr.PATH_WIFI,scheduler.selectPath(true,true));

        scheduler.acknowledge(HonHdr.PATH_LTE);
        assertEquals(HonHdr.PATH_LTE,scheduler.selectPath(true,true));

        assertEquals(1,scheduler.getWifiInFlight());
        assertEquals(1,scheduler.getLteInFlight());
        assertEquals(HonHdr.PATH_LTE,scheduler.selectPath(true,true));
    }

    @Test
    public void uplinkScheduler_usesOnlyAvailablePath() {
        UplinkPathScheduler scheduler=new UplinkPathScheduler();

        assertEquals(HonHdr.PATH_WIFI,scheduler.selectPath(true,false));
        assertEquals(HonHdr.PATH_LTE,scheduler.selectPath(false,true));
        assertEquals(0,scheduler.selectPath(false,false));
    }
}
