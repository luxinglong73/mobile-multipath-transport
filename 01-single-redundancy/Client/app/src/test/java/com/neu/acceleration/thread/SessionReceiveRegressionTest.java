package com.neu.acceleration.thread;

import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.controller.Downlink;
import com.neu.entities.*;
import org.junit.Before;
import org.junit.Test;
import java.util.concurrent.LinkedBlockingDeque;
import static org.junit.Assert.*;

public class SessionReceiveRegressionTest {
    private final Uplink uplink=Uplink.getInstance();
    private final LinkMsg state=LinkMsg.getInstance();
    private final LinkedBlockingDeque<HonData> queue=new LinkedBlockingDeque<>();
    private final DownlinkRecvRunnable receiver=new DownlinkRecvRunnable(HonHdr.PATH_WIFI,queue,state.getWifiLock());

    @Before public void setup() { uplink.beginSession(); }
    private HonData packet(PacketAttribute.packetType type,int session,int seq,byte[] body) {
        return new HonData(new HonHdr(type,HonHdr.PATH_WIFI,1,1,seq,session),body);
    }
    private byte[] ip() { byte[] p=new byte[20];p[0]=0x45;p[3]=20;p[8]=64;p[9]=17;return p; }

    @Test public void reconnectChangesIdAndClearsOldQueuesAndReceiveWindow() {
        int old=uplink.getConnSeq();
        state.getReceeNum()[3]=true;
        state.setMappedIP("10.0.0.2");
        uplink.wifiQueue.offer(packet(PacketAttribute.packetType.DATAPKG,old,3,ip()));
        Downlink.getInstance().queue.offer(packet(PacketAttribute.packetType.DATAPKG,old,3,ip()));
        int current=uplink.beginSession();
        assertTrue(current>0);assertNotEquals(old,current);assertNotEquals(1001,current);
        assertTrue(uplink.wifiQueue.isEmpty());assertTrue(Downlink.getInstance().queue.isEmpty());
        assertFalse(state.getReceeNum()[3]);assertNull(state.getMappedIP());
    }
    @Test public void staleLinkCannotChangeMappedAddress() {
        int old=uplink.getConnSeq();uplink.beginSession();
        receiver.handlePacket(packet(PacketAttribute.packetType.LINK,old,0,new byte[]{10,0,0,9}));
        assertNull(state.getMappedIP());
        receiver.handlePacket(packet(PacketAttribute.packetType.LINK,uplink.getConnSeq(),0,new byte[]{10,0,0,2}));
        assertEquals("10.0.0.2",state.getMappedIP());
    }
    @Test public void oldDataAndNakDoNotPoisonNewDedupWindow() {
        int old=uplink.getConnSeq();uplink.beginSession();
        state.getReceeNum()[23]=true;
        receiver.handlePacket(packet(PacketAttribute.packetType.NAKPKG,old,23,ip()));
        receiver.handlePacket(packet(PacketAttribute.packetType.DATAPKG,old,24,ip()));
        assertTrue(state.getReceeNum()[23]);assertFalse(state.getReceeNum()[24]);assertTrue(queue.isEmpty());
        receiver.handlePacket(packet(PacketAttribute.packetType.DATAPKG,uplink.getConnSeq(),24,ip()));
        assertEquals(1,queue.size());
    }
    @Test public void staleUplinkRejectedButCurrentBothCopiesAccepted() {
        int old=uplink.getConnSeq();uplink.beginSession();
        MyClientSocket.setReady(HonHdr.PATH_WIFI,true);MyClientSocket.setReady(HonHdr.PATH_LTE,true);
        try {
            assertFalse(uplink.enqueue(packet(PacketAttribute.packetType.DATAPKG,old,5,ip())));
            int session=uplink.getConnSeq();
            uplink.enqueueRedundant(new HonHdr(PacketAttribute.packetType.DATAPKG,HonHdr.PATH_WIFI,1,1,5,session),
                    new HonHdr(PacketAttribute.packetType.DATAPKG,HonHdr.PATH_LTE,1,1,5,session),ip());
            HonData a=uplink.wifiQueue.poll(),b=uplink.lteQueue.poll();
            assertNotNull(a);assertNotNull(b);assertEquals(session,a.getHdr().getConnSeq());
            assertEquals(session,b.getHdr().getConnSeq());assertEquals(a.getHdr().getDataSeq(),b.getHdr().getDataSeq());
            assertArrayEquals(a.getData(),b.getData());assertEquals(46,a.toByteArray().length);
        } finally { MyClientSocket.setReady(HonHdr.PATH_WIFI,false);MyClientSocket.setReady(HonHdr.PATH_LTE,false); }
    }
    @Test public void endedSessionRejectsLateReply() {
        int old=uplink.getConnSeq();uplink.endSession();
        receiver.handlePacket(packet(PacketAttribute.packetType.LINK,old,0,new byte[]{10,0,0,9}));
        assertEquals(0,uplink.getConnSeq());assertNull(state.getMappedIP());
    }
}
