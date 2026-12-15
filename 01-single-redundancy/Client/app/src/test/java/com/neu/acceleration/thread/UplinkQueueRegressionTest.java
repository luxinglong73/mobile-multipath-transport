package com.neu.acceleration.thread;

import com.neu.acceleration.controller.Uplink;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;
import com.neu.entities.MyClientSocket;
import com.neu.entities.PacketAttribute;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.net.DatagramSocket;
import java.net.DatagramPacket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.lang.reflect.Field;
import com.neu.entities.node.ProxyServer;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

public class UplinkQueueRegressionTest {
    private final Uplink uplink = Uplink.getInstance();
    private final byte[] payload = new byte[]{0x45, 0, 0, 20};

    @Before @After public void reset() {
        uplink.beginSession();
        MyClientSocket.setReady(HonHdr.PATH_WIFI, false);
        MyClientSocket.setReady(HonHdr.PATH_LTE, false);
    }

    private void send(int seq) {
        uplink.enqueueRedundant(
                new HonHdr(PacketAttribute.packetType.DATAPKG, HonHdr.PATH_WIFI, 1, 1, seq, uplink.getConnSeq()),
                new HonHdr(PacketAttribute.packetType.DATAPKG, HonHdr.PATH_LTE, 1, 1, seq, uplink.getConnSeq()), payload);
    }

    @Test public void bothAvailablePathsKeepIdenticalLogicalPacketAndProxy26Layout() {
        MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
        MyClientSocket.setReady(HonHdr.PATH_LTE, true);
        send(71);
        HonData wifi = uplink.wifiQueue.poll();
        HonData lte = uplink.lteQueue.poll();
        assertNotNull(wifi);
        assertNotNull(lte);
        assertNotSame(wifi.getHdr(), lte.getHdr());
        assertEquals(71, wifi.getHdr().getDataSeq());
        assertEquals(71, lte.getHdr().getDataSeq());
        assertArrayEquals(wifi.getData(), lte.getData());
        assertArrayEquals(payload, wifi.getData());
        assertEquals(26 + payload.length, wifi.toByteArray().length);
        assertEquals(HonHdr.PATH_WIFI, wifi.toByteArray()[25]);
        assertEquals(HonHdr.PATH_LTE, lte.toByteArray()[25]);
    }

    @Test public void unavailableLteDoesNotAccumulateThousandsOfRedundantCopies() {
        MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
        for (int i = 1; i <= 10000; i++) {
            send(i);
            assertEquals(i, uplink.wifiQueue.poll().getHdr().getDataSeq());
        }
        assertTrue(uplink.lteQueue.isEmpty());
    }

    @Test(timeout=5000) public void redundantCopiesActuallyReachBothProxySockets() throws Exception {
        Field wifiChannel = MyClientSocket.class.getDeclaredField("wifiChannel");
        Field lteChannel = MyClientSocket.class.getDeclaredField("lteChannel");
        Field wifiDestination = ProxyServer.class.getDeclaredField("ProxyWifiAddr");
        Field lteDestination = ProxyServer.class.getDeclaredField("ProxyLteAddr");
        Field[] fields = {wifiChannel, lteChannel, wifiDestination, lteDestination};
        Object[] previous = new Object[fields.length];
        for (int i = 0; i < fields.length; i++) {
            fields[i].setAccessible(true);
            previous[i] = fields[i].get(null);
        }
        Thread wifiSender = null;
        Thread lteSender = null;
        try (DatagramSocket wifiProxy = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramSocket lteProxy = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramChannel wifi = DatagramChannel.open();
             DatagramChannel lte = DatagramChannel.open()) {
            wifiProxy.setSoTimeout(1000);
            lteProxy.setSoTimeout(1000);
            wifiChannel.set(null, wifi);
            lteChannel.set(null, lte);
            wifiDestination.set(null, new InetSocketAddress(InetAddress.getLoopbackAddress(), wifiProxy.getLocalPort()));
            lteDestination.set(null, new InetSocketAddress(InetAddress.getLoopbackAddress(), lteProxy.getLocalPort()));
            MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
            MyClientSocket.setReady(HonHdr.PATH_LTE, true);
            wifiSender = new Thread(new UplinkSendRunnable(HonHdr.PATH_WIFI, uplink.wifiQueue, LinkMsg.getInstance().getWifiLock()));
            lteSender = new Thread(new UplinkSendRunnable(HonHdr.PATH_LTE, uplink.lteQueue, LinkMsg.getInstance().getLteLock()));
            wifiSender.setDaemon(true);
            lteSender.setDaemon(true);
            wifiSender.start();
            lteSender.start();
            send(76);
            DatagramPacket wifiPacket = new DatagramPacket(new byte[1600], 1600);
            DatagramPacket ltePacket = new DatagramPacket(new byte[1600], 1600);
            wifiProxy.receive(wifiPacket);
            lteProxy.receive(ltePacket);
            HonData wifiData = new HonData(java.util.Arrays.copyOf(wifiPacket.getData(), wifiPacket.getLength()));
            HonData lteData = new HonData(java.util.Arrays.copyOf(ltePacket.getData(), ltePacket.getLength()));
            assertEquals(76, wifiData.getHdr().getDataSeq());
            assertEquals(76, lteData.getHdr().getDataSeq());
            assertArrayEquals(payload, wifiData.getData());
            assertArrayEquals(payload, lteData.getData());
            assertEquals(HonHdr.PATH_WIFI, wifiData.getHdr().getPathNum());
            assertEquals(HonHdr.PATH_LTE, lteData.getHdr().getPathNum());
        } finally {
            if (wifiSender != null) { wifiSender.interrupt(); wifiSender.join(500); }
            if (lteSender != null) { lteSender.interrupt(); lteSender.join(500); }
            for (int i = 0; i < fields.length; i++) fields[i].set(null, previous[i]);
        }
    }

    @Test public void lteOnlyStillSendsEveryPacketWithoutWifiBacklog() {
        MyClientSocket.setReady(HonHdr.PATH_LTE, true);
        send(72);
        assertTrue(uplink.wifiQueue.isEmpty());
        assertEquals(72, uplink.lteQueue.poll().getHdr().getDataSeq());
    }

    @Test(timeout=3000) public void stalledWifiDoesNotBlockLteAndKeepsOnlyNewestBoundedPackets() {
        MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
        MyClientSocket.setReady(HonHdr.PATH_LTE, true);
        for (int i = 1; i <= 10000; i++) {
            send(i);
            assertEquals(i, uplink.lteQueue.poll().getHdr().getDataSeq());
        }
        assertEquals(Uplink.MAX_QUEUED_PACKETS, uplink.wifiQueue.size());
        assertEquals(10000 - Uplink.MAX_QUEUED_PACKETS + 1,
                uplink.wifiQueue.poll().getHdr().getDataSeq());
    }

    @Test public void networkLossClearsOldTrafficAndReconnectRestoresRedundancy() {
        MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
        MyClientSocket.setReady(HonHdr.PATH_LTE, true);
        send(73);
        MyClientSocket.setReady(HonHdr.PATH_WIFI, false);
        assertTrue(uplink.wifiQueue.isEmpty());
        assertEquals(73, uplink.lteQueue.poll().getHdr().getDataSeq());
        send(74);
        assertTrue(uplink.wifiQueue.isEmpty());
        uplink.lteQueue.clear();
        MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
        send(75);
        assertEquals(75, uplink.wifiQueue.poll().getHdr().getDataSeq());
        assertEquals(75, uplink.lteQueue.poll().getHdr().getDataSeq());
    }

    @Test(timeout=3000) public void readyBeforeWaitDoesNotLoseNotification() throws Exception {
        MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
        UplinkSendRunnable sender = new UplinkSendRunnable(HonHdr.PATH_WIFI,
                uplink.wifiQueue, LinkMsg.getInstance().getWifiLock());
        AtomicReference<Throwable> failure = new AtomicReference<>();
        Thread worker = new Thread(sender::waitForNetwork);
        worker.setUncaughtExceptionHandler((thread, error) -> failure.set(error));
        worker.setDaemon(true);
        worker.start();
        worker.join(500);
        assertFalse(worker.isAlive());
        assertNull(failure.get());
        DownlinkRecvRunnable receiver = new DownlinkRecvRunnable(HonHdr.PATH_WIFI,
                new LinkedBlockingDeque<>(), LinkMsg.getInstance().getWifiLock());
        Thread reader = new Thread(receiver::waitForNetwork);
        reader.setUncaughtExceptionHandler((thread, error) -> failure.set(error));
        reader.setDaemon(true);
        reader.start();
        reader.join(500);
        assertFalse(reader.isAlive());
        assertNull(failure.get());
    }

    @Test(timeout=3000) public void unavailableWaitEndsWhenNetworkReturns() throws Exception {
        UplinkSendRunnable sender = new UplinkSendRunnable(HonHdr.PATH_LTE,
                uplink.lteQueue, LinkMsg.getInstance().getLteLock());
        AtomicBoolean done = new AtomicBoolean(false);
        Thread worker = new Thread(() -> { sender.waitForNetwork(); done.set(true); });
        worker.setDaemon(true);
        worker.start();
        MyClientSocket.setReady(HonHdr.PATH_LTE, true);
        worker.join(500);
        assertTrue(done.get());
    }
}
