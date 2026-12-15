package com.neu.acceleration;
import com.neu.entities.*;
import org.junit.Test;
import java.util.concurrent.LinkedBlockingQueue;
import static org.junit.Assert.*;

public class RedundancyRegressionTest {
    @Test public void actualDuplicatorPreservesBothCopiesAcrossOldLimitAndIntegerWrap() {
        LinkMsg state = new LinkMsg();
        try {
            state.activateSession(94731);
            for (int start : new int[]{999999, Integer.MAX_VALUE-1, -2}) {
                state.dataSeq.set(start);
                LinkedBlockingQueue<HonData> wifi=new LinkedBlockingQueue<>(256), lte=new LinkedBlockingQueue<>(256);
                byte[] body=new byte[]{1,2,3};
                for(int i=0;i<4;i++) {
                    Downlink.enqueueRedundant(state,body,wifi,lte);
                    HonData a=wifi.remove(),b=lte.remove();
                    assertEquals(start+i,a.getHdr().getDataSeq());
                    assertEquals(a.getHdr().getDataSeq(),b.getHdr().getDataSeq());
                    assertEquals(94731,a.getHdr().getConnSeq());assertEquals(94731,b.getHdr().getConnSeq());
                    assertEquals(PacketAttribute.packetType.DATAPKG,a.getHdr().getType());
                    assertEquals(PacketAttribute.packetType.DATAPKG,b.getHdr().getType());
                    assertArrayEquals(body,a.getData());assertArrayEquals(body,b.getData());
                }
            }
        } finally { state.destroy(); }
    }
    @Test public void receiveWindowAcceptsReorderingButNotDelayedDuplicatesOrExpiredPackets() {
        ReceiveWindow w=new ReceiveWindow();
        assertFalse(w.duplicate(999999));assertFalse(w.duplicate(1000001));
        assertFalse(w.duplicate(1000000));assertTrue(w.duplicate(999999));
        assertFalse(w.duplicate(1100000));assertTrue(w.duplicate(999999));
        w.clear();
        for(int seq : new int[]{Integer.MAX_VALUE-1,Integer.MAX_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE+1}) {
            assertFalse(w.duplicate(seq));assertTrue(w.duplicate(seq));
        }
        w.clear(); assertFalse(w.duplicate(-1));assertFalse(w.duplicate(0));assertTrue(w.duplicate(-1));
    }
    @Test public void singleLaneUsesSameDuplicator() {
        LinkMsg state=new LinkMsg();
        try {
            state.activateSession(7);
            LinkedBlockingQueue<HonData> q=new LinkedBlockingQueue<>(256);
            Downlink.enqueueRedundant(state,new byte[]{1},null,q);
            assertEquals(HonHdr.PATH_LTE,q.remove().getHdr().getPathNum());
            Downlink.enqueueRedundant(state,new byte[]{2},q,null);
            assertEquals(HonHdr.PATH_WIFI,q.remove().getHdr().getPathNum());
        } finally {state.destroy();}
    }
    @Test public void ipv4OptionsAcceptedAndTruncationRejected() {
        byte[] p=new byte[24];p[0]=0x46;p[3]=24;p[16]=10;p[19]=2;
        assertTrue(Ipv4Packet.valid(p));assertEquals("10.0.0.2",Ipv4Packet.address(p,16).getHostAddress());
        p[3]=25;assertFalse(Ipv4Packet.valid(p));assertNull(Ipv4Packet.address(p,16));
    }
    @Test public void malformedHeadersRejectedExplicitly() {
        for(byte[] packet:new byte[][]{new byte[0],new byte[25],new byte[26]}) {
            if(packet.length==26)packet[24]=99;
            try {new HonHdr(packet);fail("accepted malformed packet");}
            catch(IllegalArgumentException expected) {}
        }
    }
}
