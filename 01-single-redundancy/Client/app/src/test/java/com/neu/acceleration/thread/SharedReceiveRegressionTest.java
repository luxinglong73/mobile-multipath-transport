package com.neu.acceleration.thread;

import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;
import org.junit.Test;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.Assert.*;

public class SharedReceiveRegressionTest {
    @Test public void twoReceiversAcceptOneCopyPerSequence() throws Exception {
        LinkMsg link = LinkMsg.getInstance();
        synchronized (link) { link.setReceeNum(new boolean[1000001]); }
        DownlinkRecvRunnable wifi = new DownlinkRecvRunnable(HonHdr.PATH_WIFI, new LinkedBlockingDeque<>(), new Object());
        DownlinkRecvRunnable lte = new DownlinkRecvRunnable(HonHdr.PATH_LTE, new LinkedBlockingDeque<>(), new Object());
        AtomicInteger accepted = new AtomicInteger();
        Thread a = new Thread(() -> { for (int i=1;i<=20000;i++) if (!wifi.isRepeat(i)) accepted.incrementAndGet(); });
        Thread b = new Thread(() -> { for (int i=1;i<=20000;i++) if (!lte.isRepeat(i)) accepted.incrementAndGet(); });
        a.start(); b.start(); a.join(5000); b.join(5000);
        assertFalse(a.isAlive()); assertFalse(b.isAlive());
        assertEquals(20000, accepted.get());
    }

    @Test public void invalidSequenceCannotCrashReceiveThread() {
        DownlinkRecvRunnable receiver = new DownlinkRecvRunnable(HonHdr.PATH_WIFI, new LinkedBlockingDeque<>(), new Object());
        LinkMsg.getInstance().resetReceiveState();
        assertFalse(receiver.isRepeat(1000001));
        assertTrue(receiver.isRepeat(1000001));
        assertTrue(receiver.isRepeat(1));
    }
}
