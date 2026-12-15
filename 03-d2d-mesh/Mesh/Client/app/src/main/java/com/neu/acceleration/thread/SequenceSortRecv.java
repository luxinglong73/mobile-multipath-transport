package com.neu.acceleration.thread;

import com.neu.acceleration.controller.Downlink;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.MyClientSocket;
import com.neu.entities.PacketAttribute;
import com.neu.entities.node.ProxyServer;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.DatagramChannel;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingDeque;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class SequenceSortRecv {
    private static final int REORDER_WINDOW = 512;
    private static final long REORDER_WAIT_MS = 120;
    private static final ScheduledExecutorService REORDER_TIMER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "client-downlink-reorder");
                thread.setDaemon(true);
                return thread;
            });

    static long wifilastTimeStamp;
    static long ltelastTimeStamp;
    static long d2dlastTimeStamp;
    static long d2d2lastTimeStamp;
    static long wifiLastTotalTxBytes;
    static long lteLastTotalTxBytes;
    static long d2dLastTotalTxBytes;
    static long d2d2LastTotalTxBytes;
    public static long wifiTxBytes;
    public static long lteTxBytes;
    public static long d2dTxBytes;
    public static long d2d2TxBytes;

    private DatagramChannel lteRecvChannel;
    private DatagramChannel wifiRecvChannel;
    private final LinkedBlockingDeque<HonData> queue = Downlink.getInstance().queue;
    private final SequenceReorderBuffer<PacketWithPath> reorderBuffer =
            new SequenceReorderBuffer<>(REORDER_WINDOW, REORDER_WAIT_MS);
    private final AtomicBoolean flushScheduled = new AtomicBoolean(false);
    private static SequenceSortRecv instance;

    public static synchronized SequenceSortRecv getInstance() {
        if (instance == null) {
            instance = new SequenceSortRecv();
        }
        return instance;
    }

    public static long getMyLTESpeed() {
        long now = System.currentTimeMillis();
        long elapsed = now - ltelastTimeStamp;
        if (elapsed <= 0) return 0;
        long speed = (lteTxBytes - lteLastTotalTxBytes) * 1000 / elapsed;
        ltelastTimeStamp = now;
        lteLastTotalTxBytes = lteTxBytes;
        return speed;
    }

    public static long getMyWIFISpeed() {
        long now = System.currentTimeMillis();
        long elapsed = now - wifilastTimeStamp;
        if (elapsed <= 0) return 0;
        long speed = (wifiTxBytes - wifiLastTotalTxBytes) * 1000 / elapsed;
        wifilastTimeStamp = now;
        wifiLastTotalTxBytes = wifiTxBytes;
        return speed;
    }

    public static long getMyD2DSpeed() {
        long now = System.currentTimeMillis();
        long elapsed = now - d2dlastTimeStamp;
        if (elapsed <= 0) return 0;
        long speed = (d2dTxBytes - d2dLastTotalTxBytes) * 1000 / elapsed;
        d2dlastTimeStamp = now;
        d2dLastTotalTxBytes = d2dTxBytes;
        return speed;
    }

    public static long getMyD2D2Speed() {
        long now = System.currentTimeMillis();
        long elapsed = now - d2d2lastTimeStamp;
        if (elapsed <= 0) return 0;
        long speed = (d2d2TxBytes - d2d2LastTotalTxBytes) * 1000 / elapsed;
        d2d2lastTimeStamp = now;
        d2d2LastTotalTxBytes = d2d2TxBytes;
        return speed;
    }

    public synchronized void refreshSeq() {
        reorderBuffer.reset();
        flushScheduled.set(false);
        wifilastTimeStamp = 0;
        ltelastTimeStamp = 0;
        d2dlastTimeStamp = 0;
        d2d2lastTimeStamp = 0;
        wifiLastTotalTxBytes = 0;
        lteLastTotalTxBytes = 0;
        d2dLastTotalTxBytes = 0;
        d2d2LastTotalTxBytes = 0;
        wifiTxBytes = 0;
        lteTxBytes = 0;
        d2dTxBytes = 0;
        d2d2TxBytes = 0;
    }

    public synchronized void put(HonData honData, String pathName) throws InterruptedException {
        if (honData.getHdr().getGroupId() < 0) {
            queue.put(honData);
            return;
        }
        emit(reorderBuffer.offer(honData.getHdr().getDataSeq(),
                new PacketWithPath(honData, pathName), System.currentTimeMillis()));
        scheduleGapFlush();
    }

    private void scheduleGapFlush() {
        if (!reorderBuffer.hasGap() || !flushScheduled.compareAndSet(false, true)) {
            return;
        }
        REORDER_TIMER.schedule(() -> {
            synchronized (SequenceSortRecv.this) {
                try {
                    emit(reorderBuffer.flushExpired(System.currentTimeMillis()));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                } finally {
                    flushScheduled.set(false);
                    scheduleGapFlush();
                }
            }
        }, REORDER_WAIT_MS, TimeUnit.MILLISECONDS);
    }

    private void emit(List<PacketWithPath> packets) throws InterruptedException {
        for (PacketWithPath packet : packets) {
            sendAck(packet.honData, packet.pathName);
            queue.put(packet.honData);
        }
    }

    private void sendAck(HonData honData, String pathName) {
        HonHdr source = honData.getHdr();
        HonHdr ackHeader = new HonHdr(PacketAttribute.packetType.ACKPKG,
                source.getPathNum(), source.getProbeSeq(), source.getPathSeq(),
                source.getDataSeq(), source.getConnSeq(), source.getGroupId());
        ByteBuffer ackBuffer = ByteBuffer.wrap(new HonData(ackHeader, null).toByteArray());
        try {
            if ("wifi".equals(pathName)) {
                if (wifiRecvChannel == null) {
                    wifiRecvChannel = MyClientSocket.getWifiChannel();
                }
                wifiRecvChannel.send(ackBuffer, ProxyServer.getProxyWifiAddr());
                DownlinkRecvRunnable.wifiCountPkg++;
            } else if ("lte".equals(pathName)) {
                if (lteRecvChannel == null) {
                    lteRecvChannel = MyClientSocket.getLteChannel();
                }
                lteRecvChannel.send(ackBuffer, ProxyServer.getProxyLteAddr());
                DownlinkRecvRunnable.lteCountPkg++;
            } else if ("d2d1".equals(pathName) || "d2d2".equals(pathName)
                    || "d2d".equals(pathName)) {
                DownlinkRecvRunnable.d2dCountPkg++;
            }
        } catch (IOException e) {
            throw new RuntimeException("Failed to send downlink ACK on " + pathName, e);
        }
    }

    public static String getPathName(byte pathNum) {
        return HonHdr.getPathName(pathNum);
    }

    private static final class PacketWithPath {
        private final HonData honData;
        private final String pathName;

        private PacketWithPath(HonData honData, String pathName) {
            this.honData = honData;
            this.pathName = pathName;
        }
    }
}
