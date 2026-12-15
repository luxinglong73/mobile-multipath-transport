package com.neu.acceleration.thread;

import com.neu.acceleration.controller.Uplink;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;
import com.neu.entities.MyClientSocket;
import com.neu.entities.PacketAttribute;
import com.neu.entities.node.ProxyServer;
import org.junit.Test;

import java.lang.reflect.Field;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.LinkedBlockingQueue;

import static org.junit.Assert.*;

public class TransportRegressionTest {
    @org.junit.Before public void session() { Uplink.getInstance().beginSession(); }
    @Test
    public void readyBeforeWaitDoesNotLoseWakeup() throws Exception {
        MyClientSocket.isLteReady = true;
        UplinkSendRunnable sender = new UplinkSendRunnable(HonHdr.PATH_LTE,
                new LinkedBlockingQueue<>(), LinkMsg.getInstance().getLteLock());
        Thread waiter = new Thread(sender::waitForNetwork);
        try {
            waiter.start();
            waiter.join(500);
            assertFalse("sender waited despite ready network", waiter.isAlive());
        } finally {
            waiter.interrupt();
            waiter.join(500);
            MyClientSocket.isLteReady = false;
        }
    }

    @Test
    public void unavailableQueueIsBoundedAndReleasesReservations() {
        Uplink uplink = Uplink.getInstance();
        uplink.stop();
        uplink.beginSession();
        MyClientSocket.isLteReady = true;
        MyClientSocket.isWifiReady = false;
        try {
            for (int i = 1; i <= 1000; i++) {
                byte path = uplink.selectPath();
                uplink.sendPacket(packet(PacketAttribute.packetType.DATAPKG, path, i, new byte[]{1}));
            }
            assertEquals(256, uplink.lteQueue.size());
            assertEquals(256, uplink.getLteInFlight());
            MyClientSocket.setReady(HonHdr.PATH_LTE, false);
            assertEquals(0, uplink.lteQueue.size());
            assertEquals(0, uplink.getLteInFlight());
        } finally {
            uplink.stop();
            MyClientSocket.isLteReady = false;
        }
    }

    @Test
    public void senderTransmitsOneCopyWithTheSelectedPath() throws Exception {
        try (DatagramSocket server = new DatagramSocket(new InetSocketAddress("127.0.0.1", 0));
             DatagramChannel channel = DatagramChannel.open()) {
            server.setSoTimeout(1500);
            channel.bind(new InetSocketAddress("127.0.0.1", 0));
            Field socketField = MyClientSocket.class.getDeclaredField("lteChannel");
            Field addressField = ProxyServer.class.getDeclaredField("ProxyLteAddr");
            socketField.setAccessible(true);
            addressField.setAccessible(true);
            Object oldChannel = socketField.get(null);
            Object oldAddress = addressField.get(null);
            socketField.set(null, channel);
            addressField.set(null, server.getLocalSocketAddress());
            MyClientSocket.isLteReady = true;
            LinkedBlockingQueue<HonData> queue = new LinkedBlockingQueue<>();
            Thread sender = new Thread(new UplinkSendRunnable(HonHdr.PATH_LTE, queue,
                    LinkMsg.getInstance().getLteLock()));
            try {
                sender.start();
                queue.put(packet(PacketAttribute.packetType.DATAPKG, HonHdr.PATH_LTE, 200, new byte[]{7, 8, 9}));
                DatagramPacket received = new DatagramPacket(new byte[1024], 1024);
                server.receive(received);
                byte[] wire = java.util.Arrays.copyOf(received.getData(), received.getLength());
                HonData decoded = new HonData(wire);
                assertEquals(29, wire.length);
                assertEquals(HonHdr.PATH_LTE, decoded.getHdr().getPathNum());
                assertEquals(200, decoded.getHdr().getDataSeq());
                assertArrayEquals(new byte[]{7, 8, 9}, decoded.getData());
                server.setSoTimeout(100);
                try {
                    server.receive(received);
                    fail("unexpected redundant copy");
                } catch (java.net.SocketTimeoutException expected) { }
            } finally {
                sender.interrupt();
                sender.join(1000);
                socketField.set(null, oldChannel);
                addressField.set(null, oldAddress);
                MyClientSocket.isLteReady = false;
                Uplink.getInstance().stop();
            }
        }
    }

    @Test
    public void malformedDatagramsDoNotKillDownlinkReceiver() throws Exception {
        try (DatagramSocket server = new DatagramSocket(new InetSocketAddress("127.0.0.1", 0)); DatagramChannel channel = DatagramChannel.open()) {
            channel.bind(new InetSocketAddress("127.0.0.1", 0));
            Field socketField = MyClientSocket.class.getDeclaredField("lteChannel");
            socketField.setAccessible(true);
            Object oldChannel = socketField.get(null);
            socketField.set(null, channel);
            MyClientSocket.isLteReady = true;
            Field addressField = ProxyServer.class.getDeclaredField("ProxyLteAddr");
            addressField.setAccessible(true);
            Object oldAddress = addressField.get(null);
            addressField.set(null, server.getLocalSocketAddress());
            LinkMsg.getInstance().setMappedIP(null);
            Thread receiver = new Thread(new DownlinkRecvRunnable(HonHdr.PATH_LTE,
                    new LinkedBlockingDeque<>(), LinkMsg.getInstance().getLteLock()));
            try {
                receiver.start();
                server.send(new DatagramPacket(new byte[8], 8, channel.getLocalAddress()));
                byte[] badLink = packet(PacketAttribute.packetType.LINK, HonHdr.PATH_LTE, 0, new byte[]{1}).toByteArray();
                server.send(new DatagramPacket(badLink, badLink.length, channel.getLocalAddress()));
                byte[] goodLink = packet(PacketAttribute.packetType.LINK, HonHdr.PATH_LTE, 0,
                        InetAddress.getByName("10.0.0.2").getAddress()).toByteArray();
                server.send(new DatagramPacket(goodLink, goodLink.length, channel.getLocalAddress()));
                long deadline = System.nanoTime() + 1_000_000_000L;
                while (LinkMsg.getInstance().getMappedIP() == null && System.nanoTime() < deadline)
                    Thread.sleep(5);
                assertEquals("10.0.0.2", LinkMsg.getInstance().getMappedIP());
                assertTrue(receiver.isAlive());
            } finally {
                receiver.interrupt();
                receiver.join(1000);
                socketField.set(null, oldChannel);
                addressField.set(null, oldAddress);
                MyClientSocket.isLteReady = false;
            }
        }
    }

    private static HonData packet(PacketAttribute.packetType type, byte path, int seq, byte[] data) {
        return new HonData(new HonHdr(type, path, 1, 1, seq, Uplink.getInstance().getConnSeq()), data);
    }
}
