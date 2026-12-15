package com.neu.acceleration;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;
import com.neu.entities.PacketAttribute;
import java.nio.ByteBuffer;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.Test;
import static org.junit.Assert.*;

public class ServerRegressionTest {
    private HonData packet(int seq, byte path) {
        return new HonData(new HonHdr(PacketAttribute.packetType.DATAPKG, path,1,1,seq,1001), new byte[]{0x45,0,0,20});
    }
    @Test public void blockedPathDoesNotBlockHealthyPath() {
        LinkedBlockingQueue<HonData> slow = new LinkedBlockingQueue<>(256);
        LinkedBlockingQueue<HonData> healthy = new LinkedBlockingQueue<>(256);
        for (int seq=1;seq<=10000;seq++) {
            Downlink.enqueueCopy(slow,packet(seq,HonHdr.PATH_WIFI));
            Downlink.enqueueCopy(healthy,packet(seq,HonHdr.PATH_LTE));
            assertEquals(seq,healthy.poll().getHdr().getDataSeq());
        }
        assertEquals(256,slow.size());
        assertEquals(9745,slow.poll().getHdr().getDataSeq());
    }
    @Test public void bothDownlinkCopiesRetainWireLayoutAndPayload() {
        HonData a=packet(37,HonHdr.PATH_WIFI), b=packet(37,HonHdr.PATH_LTE);
        assertEquals(a.getHdr().getDataSeq(),b.getHdr().getDataSeq());
        assertArrayEquals(a.getData(),b.getData());
        assertEquals(30,a.toByteArray().length);
        assertEquals(HonHdr.PATH_WIFI,a.toByteArray()[25]);
        assertEquals(HonHdr.PATH_LTE,b.toByteArray()[25]);
    }
    @Test public void emptyTunReadsPauseButDataIsPreserved() {
        ByteBuffer empty=ByteBuffer.allocate(1600);
        long start=System.nanoTime();
        for(int i=0;i<20;i++) assertTrue(Downlink.pauseIfEmpty(empty));
        assertTrue(System.nanoTime()-start>=10000000L);
        empty.put((byte)0x45);
        assertFalse(Downlink.pauseIfEmpty(empty));
        assertEquals(1,empty.position());
        assertEquals((byte)0x45,empty.get(0));
    }
    @Test public void sharedDedupAcceptsExactlyOneCopy() throws Exception {
        LinkMsg link = new LinkMsg();
        try {
            AtomicInteger accepted = new AtomicInteger();
            Runnable receive=() -> {for(int i=1;i<=20000;i++) if(!link.markReceived(i)) accepted.incrementAndGet();};
            Thread a=new Thread(receive), b=new Thread(receive);
            a.start();b.start();a.join(5000);b.join(5000);
            assertFalse(a.isAlive());assertFalse(b.isAlive());
            assertEquals(20000,accepted.get());
            assertTrue(link.markReceived(-100000));assertFalse(link.markReceived(1000001));
        } finally { link.destroy(); }
    }
}
