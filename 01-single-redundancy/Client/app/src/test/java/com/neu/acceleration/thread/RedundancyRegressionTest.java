package com.neu.acceleration.thread;
import com.neu.entities.*;
import com.neu.acceleration.controller.Uplink;
import org.junit.Test;
import java.util.concurrent.LinkedBlockingDeque;
import static org.junit.Assert.*;

public class RedundancyRegressionTest {
    private HonData data(int seq,int session) {
        byte[] ip=new byte[20];ip[0]=0x45;ip[3]=20;
        return new HonData(new HonHdr(PacketAttribute.packetType.DATAPKG,HonHdr.PATH_WIFI,1,1,seq,session),ip);
    }
    @Test public void bothReceiversAcceptOnlyOneBusinessCopyPastMillionPackets() {
        int session=Uplink.getInstance().beginSession();
        LinkedBlockingDeque<HonData> q=new LinkedBlockingDeque<>(256);
        DownlinkRecvRunnable wifi=new DownlinkRecvRunnable(HonHdr.PATH_WIFI,q,new Object());
        DownlinkRecvRunnable lte=new DownlinkRecvRunnable(HonHdr.PATH_LTE,q,new Object());
        for (int i=999998;i<1000005;i++) {
            wifi.handlePacket(data(i,session));lte.handlePacket(data(i,session));
        }
        assertEquals(7,q.size());
    }
    @Test public void slowTunCannotBlockReceiversOrGrowQueueWithoutBound() {
        int session=Uplink.getInstance().beginSession();
        LinkedBlockingDeque<HonData> q=new LinkedBlockingDeque<>(256);
        DownlinkRecvRunnable r=new DownlinkRecvRunnable(HonHdr.PATH_WIFI,q,new Object());
        for(int i=1;i<=10000;i++)r.handlePacket(data(i,session));
        assertEquals(256,q.size());assertEquals(9745,q.remove().getHdr().getDataSeq());
    }
    @Test public void malformedAckDoesNotPreventFollowingBusinessPacket() {
        int session=Uplink.getInstance().beginSession();
        LinkedBlockingDeque<HonData> q=new LinkedBlockingDeque<>(256);
        DownlinkRecvRunnable r=new DownlinkRecvRunnable(HonHdr.PATH_WIFI,q,new Object());
        r.handlePacket(new HonData(new HonHdr(PacketAttribute.packetType.ACKPKG,HonHdr.PATH_WIFI,1,1,1,session),new byte[0]));
        r.handlePacket(data(2,session));
        assertEquals(1,q.size());
    }
    @Test public void lteArrivalDoesNotClaimWifiDelivery() {
        int session=Uplink.getInstance().beginSession();
        LinkedBlockingDeque<HonData> q=new LinkedBlockingDeque<>(256);
        DownlinkRecvRunnable lte=new DownlinkRecvRunnable(HonHdr.PATH_LTE,q,new Object());
        lte.handlePacket(data(19,session));
        assertTrue(LinkMsg.getInstance().hasReceived(19,false));
        assertFalse(LinkMsg.getInstance().hasReceived(19,true));
        new DownlinkRecvRunnable(HonHdr.PATH_WIFI,q,new Object()).handlePacket(data(19,session));
        assertTrue(LinkMsg.getInstance().hasReceived(19,true));
        assertEquals(1,q.size());
    }
    @Test public void serialWindowCrossesSignedBoundaryAndRejectsDelayedCopies() {
        ReceiveWindow w=new ReceiveWindow();
        assertFalse(w.duplicate(Integer.MAX_VALUE));assertFalse(w.duplicate(Integer.MIN_VALUE));
        assertTrue(w.duplicate(Integer.MAX_VALUE));
        w.clear();assertFalse(w.duplicate(-1));assertFalse(w.duplicate(0));assertTrue(w.duplicate(-1));
    }
}
