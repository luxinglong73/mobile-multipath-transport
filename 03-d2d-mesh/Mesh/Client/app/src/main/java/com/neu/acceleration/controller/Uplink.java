package com.neu.acceleration.controller;

import android.os.Handler;
import android.util.Log;
import com.neu.acceleration.thread.PingRunnable;
import com.neu.acceleration.thread.UplinkSendRunnable;
import com.neu.acceleration.d2d.ConnectionIdentity;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;
import com.neu.entities.MyClientSocket;
import com.neu.entities.PacketAttribute;
import com.neu.entities.components.LoadingDialog;
import com.neu.entities.components.MainActivity;
import com.neu.entities.node.ProxyServer;
import com.neu.utils.Util;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.SocketException;
import java.net.UnknownHostException;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.UUID;

public class Uplink {
    private static final String TAG = "Uplink";

    public static final byte PATHCTRL_AUTO = 0;
    public static final byte PATHCTRL_D2D_ONLY = 1;
    public static final byte PATHCTRL_D2D_MULTI_ONLY = 2;
    public static final byte D2D_MULTI_HELPER_MASK = 0x03;

    public static Uplink instance = null;
    public LinkedBlockingQueue<HonData> wifiQueue = new LinkedBlockingQueue<>();
    public LinkedBlockingQueue<HonData> lteQueue = new LinkedBlockingQueue<>();
    public LinkedBlockingQueue<HonData> d2dQueue = new LinkedBlockingQueue<>();
    public LinkedBlockingQueue<HonData> d2d2Queue = new LinkedBlockingQueue<>();
    Thread sendWiFiThread = null;
    Thread sendLTEThread = null;
    public Thread pingThread;
    public String serverAddr = null;
    public byte[] ANDROID_ID;
    private UUID sessionId;
    private int connSeq;
    private Thread mrttProbeThread;
    LinkMsg linkMsg = LinkMsg.getInstance();

    public static Uplink getInstance() {
        if (instance == null) {
            synchronized (Uplink.class) {
                if (instance == null) {
                    instance = new Uplink();
                }
            }
        }
        return instance;
    }

    public void run() throws UnknownHostException, SocketException, InterruptedException {
        if (sendWiFiThread == null) {
            sendWiFiThread = new Thread(new UplinkSendRunnable(HonHdr.PATH_WIFI, wifiQueue, linkMsg.getWifiLock()));
        }
        if (sendLTEThread == null) {
            sendLTEThread = new Thread(new UplinkSendRunnable(HonHdr.PATH_LTE, lteQueue, linkMsg.getLteLock()));
        }
        if (!sendWiFiThread.isAlive()) {
            sendWiFiThread.start();
        }
        if (!sendLTEThread.isAlive()) {
            sendLTEThread.start();
        }
    }

    public void runWifi() throws UnknownHostException, SocketException, InterruptedException {
        if (sendWiFiThread == null || sendWiFiThread.isInterrupted() || !sendWiFiThread.isAlive()) {
            sendWiFiThread = new Thread(new UplinkSendRunnable(HonHdr.PATH_WIFI, wifiQueue, linkMsg.getWifiLock()));
        }
        if (!sendWiFiThread.isAlive()) {
            sendWiFiThread.start();
        }
    }

    public void stopWifi() throws UnknownHostException, SocketException, InterruptedException {
        if (sendWiFiThread != null && !sendWiFiThread.isInterrupted()) {
            sendWiFiThread.interrupt();
        }
    }

    public void runLte() throws UnknownHostException, SocketException, InterruptedException {
        if (sendLTEThread == null || sendLTEThread.isInterrupted() || !sendLTEThread.isAlive()) {
            sendLTEThread = new Thread(new UplinkSendRunnable(HonHdr.PATH_LTE, lteQueue, linkMsg.getLteLock()));
        }
        if (!sendLTEThread.isAlive()) {
            sendLTEThread.start();
        }
    }

    public void stopLte() throws UnknownHostException, SocketException, InterruptedException {
        if (sendLTEThread != null && !sendLTEThread.isInterrupted()) {
            sendLTEThread.interrupt();
        }
    }

    public void runPing() {
        if (pingThread == null || pingThread.isInterrupted() || !pingThread.isAlive()) {
            pingThread = new Thread(new PingRunnable());
            if (!pingThread.isAlive()) {
                pingThread.start();
            }
        }
    }

    public void stopPing() {
        if (pingThread != null && !pingThread.isInterrupted()) {
            pingThread.interrupt();
        }
    }

    public void initLink(LoadingDialog dialog) throws InterruptedException {
        ensureConnectionIdentity();

        HonData wifiData = new HonData(
                new HonHdr(PacketAttribute.packetType.LINK, HonHdr.PATH_WIFI, 1, 1, 0, connSeq, 0),
                ANDROID_ID);
        HonData lteData = new HonData(
                new HonHdr(PacketAttribute.packetType.LINK, HonHdr.PATH_LTE, 1, 1, 0, connSeq, 0),
                ANDROID_ID);
        HonData d2dData = new HonData(
                new HonHdr(PacketAttribute.packetType.LINK, HonHdr.PATH_D2D_1, 1, 1, 0, connSeq, 0),
                ANDROID_ID);
        HonData d2d2Data = new HonData(
                new HonHdr(PacketAttribute.packetType.LINK, HonHdr.PATH_D2D_2, 1, 1, 0, connSeq, 0),
                ANDROID_ID);

        Handler handler = new Handler();
        handler.postDelayed(new Runnable() {
            @Override
            public void run() {
                UplinkScheduler scheduler = UplinkScheduler.getInstance();
                if (scheduler.isD2dMultiOnly()) {
                    int mask = scheduler.getActiveD2dMask();
                    if ((mask & 0x01) != 0) {
                        sendPacket(d2dData);
                    }
                    if ((mask & 0x02) != 0) {
                        sendPacket(d2d2Data);
                    }
                } else if (scheduler.isD2dOnly()) {
                    sendPacket(d2dData);
                } else if (MyClientSocket.isWifiReady) {
                    sendPacket(wifiData);
                } else if (MyClientSocket.isLteReady) {
                    sendPacket(lteData);
                } else if (scheduler.isD2dEnabled()) {
                    sendPacket(d2dData);
                }

                if (linkMsg.getMappedIP() != null) {
                    if (scheduler.isD2dMultiOnly()) {
                        sendPathControl(PATHCTRL_D2D_MULTI_ONLY);
                    } else if (scheduler.isD2dOnly()) {
                        sendPathControl(PATHCTRL_D2D_ONLY);
                    }
                    handler.removeCallbacks(this);
                    MainActivity.sendMsg(0, linkMsg.getMappedIP());
                    dialog.dismiss();
                } else {
                    handler.postDelayed(this, 1000);
                }
            }
        }, 0);
    }

    public void setD2dOnly(boolean enabled) {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.setMode(enabled ? UplinkScheduler.Mode.D2D_ONLY : UplinkScheduler.Mode.AUTO);
        sendPathControl(enabled ? PATHCTRL_D2D_ONLY : PATHCTRL_AUTO);
    }

    public void setD2dMultiOnly(boolean enabled) {
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.setMode(enabled ? UplinkScheduler.Mode.D2D_MULTI_ONLY : UplinkScheduler.Mode.AUTO);
        sendPathControl(enabled ? PATHCTRL_D2D_MULTI_ONLY : PATHCTRL_AUTO,
                (byte) scheduler.getActiveD2dMask());
    }

    public void sendPathControl(byte mode) {
        sendPathControl(mode, (byte) UplinkScheduler.getInstance().getActiveD2dMask());
    }

    public void sendPathControl(byte mode, byte helperMask) {
        ensureConnectionIdentity();
        byte[] payload;
        if (mode == PATHCTRL_D2D_MULTI_ONLY) {
            payload = new byte[ANDROID_ID.length + 2];
            payload[0] = mode;
            payload[1] = (byte) (helperMask & D2D_MULTI_HELPER_MASK);
            System.arraycopy(ANDROID_ID, 0, payload, 2, ANDROID_ID.length);
            if ((payload[1] & 0x01) != 0) {
                queuePathControl(HonHdr.PATH_D2D_1, payload);
            }
            if ((payload[1] & 0x02) != 0) {
                queuePathControl(HonHdr.PATH_D2D_2, payload);
            }
        } else {
            payload = new byte[ANDROID_ID.length + 1];
            payload[0] = mode;
            System.arraycopy(ANDROID_ID, 0, payload, 1, ANDROID_ID.length);
            if ((helperMask & 0x01) != 0 || mode == PATHCTRL_D2D_ONLY) {
                queuePathControl(HonHdr.PATH_D2D_1, payload);
            }
            if ((helperMask & 0x02) != 0) {
                queuePathControl(HonHdr.PATH_D2D_2, payload);
            }
        }

        // LTE is the most reliable way to clear or update a forced policy when it is available.
        // The proxy treats this as control state only and does not turn it into a D2D mapping.
        if (MyClientSocket.isLteReady) {
            queuePathControl(HonHdr.PATH_LTE, payload);
        }
        Log.i(TAG, "PATHCTRL queued, mode=" + mode + ", helperMask=" + helperMask);
    }

    private void queuePathControl(byte pathNum, byte[] payload) {
        sendPacket(new HonData(new HonHdr(PacketAttribute.packetType.PATHCTRL,
                pathNum, 1, 1, 0, connSeq, -1), payload));
    }

    public synchronized void sendPacket(HonData honData) {
        sendPacketInternal(honData, true);
    }

    /** Queue an already registered retransmission without changing scheduler sendCount. */
    public synchronized void sendRetransmission(HonData honData) {
        sendPacketInternal(honData, false);
    }

    private void sendPacketInternal(HonData honData, boolean countForScheduler) {
        LinkedBlockingQueue<HonData> queue;
        byte pathNum = honData.getHdr().getPathNum();
        if (pathNum == HonHdr.PATH_WIFI) {
            queue = wifiQueue;
        } else if (pathNum == HonHdr.PATH_LTE) {
            queue = lteQueue;
        } else if (pathNum == HonHdr.PATH_D2D_1) {
            queue = d2dQueue;
        } else if (pathNum == HonHdr.PATH_D2D_2) {
            queue = d2d2Queue;
        } else {
            queue = wifiQueue;
        }

        try {
            if (countForScheduler && honData.getHdr().getType() == PacketAttribute.packetType.DATAPKG) {
                int wireBytes = 30 + (honData.getData() == null ? 0 : honData.getData().length);
                UplinkScheduler.getInstance().recordPacketQueued(
                        pathNum, honData.getHdr().getDataSeq(), wireBytes);
            }
            queue.put(honData);
            Log.d(TAG, "Packet queued, type=" + honData.getHdr().getType() + ", path=" + pathNum);
        } catch (InterruptedException e) {
            if (countForScheduler && honData.getHdr().getType() == PacketAttribute.packetType.DATAPKG) {
                int wireBytes = 30 + (honData.getData() == null ? 0 : honData.getData().length);
                UplinkScheduler.getInstance().recordPacketSendFailed(
                        pathNum, honData.getHdr().getDataSeq(), wireBytes);
            }
            Thread.currentThread().interrupt();
            throw new RuntimeException(e);
        }
    }

    private void ensureAndroidId() {
        if (ANDROID_ID != null && ANDROID_ID.length > 0) {
            return;
        }
        ANDROID_ID = MainActivity.getAndroidId(MainActivity.getContext()).getBytes(StandardCharsets.UTF_8);
    }

    private synchronized void ensureConnectionIdentity() {
        ensureAndroidId();
        if (sessionId == null) {
            sessionId = UUID.nameUUIDFromBytes("splb-standalone".getBytes(StandardCharsets.UTF_8));
        }
        if (connSeq <= 0) {
            connSeq = ConnectionIdentity.deriveConnSeq(sessionId,
                    new String(ANDROID_ID, StandardCharsets.UTF_8));
        }
    }

    public synchronized void configureSession(UUID sessionId) {
        if (sessionId == null) {
            throw new IllegalArgumentException("sessionId is required");
        }
        this.sessionId = sessionId;
        this.connSeq = 0;
        ensureConnectionIdentity();
    }

    public synchronized UUID getSessionId() {
        ensureConnectionIdentity();
        return sessionId;
    }

    public synchronized int getConnSeq() {
        ensureConnectionIdentity();
        return connSeq;
    }

    public void runLink(byte pathNum) {
        DatagramChannel channel;
        InetSocketAddress dstAddr;
        if (pathNum == HonHdr.PATH_WIFI) {
            channel = MyClientSocket.getWifiChannel();
            dstAddr = ProxyServer.getProxyWifiAddr();
        } else {
            channel = MyClientSocket.getLteChannel();
            dstAddr = ProxyServer.getProxyLteAddr();
        }

        Thread linkSendThread = new Thread(() -> {
            HonHdr hdr = new HonHdr(PacketAttribute.packetType.LINK, pathNum, 1, 1, 0,
                    getConnSeq(), 0);
            HonData honData = new HonData(hdr, Uplink.getInstance().ANDROID_ID);
            ByteBuffer sendBuffer = ByteBuffer.wrap(honData.toByteArray());
            try {
                channel.send(sendBuffer, dstAddr);
            } catch (IOException e) {
                throw new RuntimeException(e);
            }
        });

        Thread linkRecvThread = new Thread(() -> {
            ByteBuffer byteBuffer = ByteBuffer.allocate(PacketAttribute.BUF_LENGTH);
            while (!Thread.currentThread().isInterrupted()) {
                byteBuffer.clear();
                try {
                    channel.receive(byteBuffer);
                    byteBuffer.flip();
                    HonData honData = new HonData(Util.buffer2byte(byteBuffer));
                    if (honData.getHdr().getType() == PacketAttribute.packetType.LINK) {
                        InetAddress mappedIP = InetAddress.getByAddress(honData.getData());
                        System.out.println(mappedIP);
                    } else {
                        System.out.println("Receive wrong packet in linkRecvThread!");
                    }
                } catch (IOException e) {
                    throw new RuntimeException(e);
                }
            }
        });
        linkSendThread.start();
        linkRecvThread.start();
    }

    public synchronized void startMrttProbes() {
        if (mrttProbeThread != null) mrttProbeThread.interrupt();
        final int session = connSeq;
        mrttProbeThread = new Thread(() -> {
            try {
                while (!Thread.currentThread().isInterrupted()) {
                    synchronized (Uplink.this) {
                        if (session != connSeq || Thread.currentThread().isInterrupted()) return;
                        for (HonData probe : UplinkScheduler.getInstance().createMrttProbes(session)) {
                            byte path = probe.getHdr().getPathNum();
                            LinkedBlockingQueue<HonData> queue = path == HonHdr.PATH_WIFI ? wifiQueue
                                    : path == HonHdr.PATH_LTE ? lteQueue
                                    : path == HonHdr.PATH_D2D_2 ? d2d2Queue : d2dQueue;
                            queue.offer(probe);
                        }
                    }
                    Thread.sleep(250);
                }
            } catch (InterruptedException ignored) { Thread.currentThread().interrupt(); }
        }, "mRTT-probes");
        mrttProbeThread.start();
    }

    public synchronized void stop() {
        if (mrttProbeThread != null) { mrttProbeThread.interrupt(); mrttProbeThread = null; }
        if (sendLTEThread != null) {
            sendLTEThread.interrupt();
        }
        if (sendWiFiThread != null) {
            sendWiFiThread.interrupt();
        }
        stopPing();
    }

    /** Remove packets belonging to the experiment session that just stopped. */
    public synchronized void clearQueues() {
        wifiQueue.clear();
        lteQueue.clear();
        d2dQueue.clear();
        d2d2Queue.clear();
        UplinkScheduler.getInstance().reset();
    }
}
