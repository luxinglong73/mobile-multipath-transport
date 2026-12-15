package com.neu.acceleration.debug;

import android.util.Log;

import com.neu.acceleration.controller.Uplink;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;

import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 上行链路按秒聚合统计，避免逐包日志影响吞吐。
 */
public class UplinkTrafficMonitor {
    private static final String TAG = "Uplink_Rate";

    private final Uplink uplink;
    private final ScheduledExecutorService reporter;
    private final AtomicLong tunPackets = new AtomicLong();
    private final AtomicLong tunBytes = new AtomicLong();
    private final AtomicLong noPathPackets = new AtomicLong();
    private final PathCounters wifi = new PathCounters();
    private final PathCounters lte = new PathCounters();

    private ScheduledFuture<?> reportTask;
    private volatile long lastReportNanos;

    public UplinkTrafficMonitor(Uplink uplink) {
        this.uplink = uplink;
        this.reporter = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "uplink-rate-reporter");
            thread.setDaemon(true);
            return thread;
        });
    }

    public synchronized void start() {
        if (!Output.showUplinkRate
                || (reportTask != null && !reportTask.isCancelled() && !reportTask.isDone())) {
            return;
        }
        resetCounters();
        lastReportNanos = System.nanoTime();
        reportTask = reporter.scheduleAtFixedRate(
                this::reportSafely,
                1,
                1,
                TimeUnit.SECONDS
        );
    }

    public synchronized void stop() {
        if (reportTask != null) {
            reportTask.cancel(false);
            reportTask = null;
        }
        resetCounters();
    }

    public void recordTunRead(int bytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        tunPackets.incrementAndGet();
        tunBytes.addAndGet(bytes);
    }

    public void recordNoPath() {
        if (Output.showUplinkRate) {
            noPathPackets.incrementAndGet();
        }
    }

    public void recordEnqueue(HonData honData) {
        if (!Output.showUplinkRate || !isUplinkPayload(honData)) {
            return;
        }
        PathCounters counters = counters(honData.getHdr().getPathNum());
        counters.enqueuedPackets.incrementAndGet();
        counters.enqueuedPayloadBytes.addAndGet(payloadLength(honData));
        if (honData.getHdr().getType() == PacketAttribute.packetType.RETRANS) {
            counters.retransmissionPackets.incrementAndGet();
        }
    }

    public void recordSent(HonData honData, int wireBytes) {
        if (!Output.showUplinkRate || !isUplinkPayload(honData)) {
            return;
        }
        PathCounters counters = counters(honData.getHdr().getPathNum());
        counters.sentPackets.incrementAndGet();
        counters.sentPayloadBytes.addAndGet(payloadLength(honData));
        counters.sentWireBytes.addAndGet(Math.max(0, wireBytes));
    }

    public void recordSendFailure(byte pathNum) {
        if (Output.showUplinkRate) {
            counters(pathNum).sendFailures.incrementAndGet();
        }
    }

    private void reportSafely() {
        try {
            report();
        } catch (RuntimeException e) {
            Log.e(TAG, "统计上行速率失败", e);
        }
    }

    private void report() {
        long now = System.nanoTime();
        long elapsedNanos = now - lastReportNanos;
        lastReportNanos = now;
        if (elapsedNanos <= 0) {
            return;
        }

        long currentTunPackets = tunPackets.getAndSet(0);
        long currentTunBytes = tunBytes.getAndSet(0);
        long currentNoPathPackets = noPathPackets.getAndSet(0);
        PathSnapshot wifiSnapshot = wifi.snapshotAndReset();
        PathSnapshot lteSnapshot = lte.snapshotAndReset();

        String message = String.format(
                Locale.US,
                "TUN读取=%d包/s %.2fMbit/s | 入队 wifi=%d包/s %.2fMbit/s "
                        + "lte=%d包/s %.2fMbit/s 无可用路径=%d包/s 重传入队(wifi/lte)=%d/%d | "
                        + "实际发送 wifi=%d包/s payload=%.2fMbit/s wire=%.2fMbit/s fail=%d "
                        + "lte=%d包/s payload=%.2fMbit/s wire=%.2fMbit/s fail=%d | "
                        + "队列(wifi/lte)=%d/%d 在途(wifi/lte)=%d/%d RTO(wifi/lte)=%d/%dms",
                packetRate(currentTunPackets, elapsedNanos),
                bitRate(currentTunBytes, elapsedNanos),
                packetRate(wifiSnapshot.enqueuedPackets, elapsedNanos),
                bitRate(wifiSnapshot.enqueuedPayloadBytes, elapsedNanos),
                packetRate(lteSnapshot.enqueuedPackets, elapsedNanos),
                bitRate(lteSnapshot.enqueuedPayloadBytes, elapsedNanos),
                packetRate(currentNoPathPackets, elapsedNanos),
                wifiSnapshot.retransmissionPackets,
                lteSnapshot.retransmissionPackets,
                packetRate(wifiSnapshot.sentPackets, elapsedNanos),
                bitRate(wifiSnapshot.sentPayloadBytes, elapsedNanos),
                bitRate(wifiSnapshot.sentWireBytes, elapsedNanos),
                wifiSnapshot.sendFailures,
                packetRate(lteSnapshot.sentPackets, elapsedNanos),
                bitRate(lteSnapshot.sentPayloadBytes, elapsedNanos),
                bitRate(lteSnapshot.sentWireBytes, elapsedNanos),
                lteSnapshot.sendFailures,
                uplink.wifiQueue.size(),
                uplink.lteQueue.size(),
                uplink.getWifiInFlight(),
                uplink.getLteInFlight(),
                uplink.getWifiRtoMillis(),
                uplink.getLteRtoMillis()
        );
        Log.i(TAG, message);
    }

    private PathCounters counters(byte pathNum) {
        return pathNum == HonHdr.PATH_WIFI ? wifi : lte;
    }

    private boolean isUplinkPayload(HonData honData) {
        PacketAttribute.packetType type = honData.getHdr().getType();
        return type == PacketAttribute.packetType.DATAPKG
                || type == PacketAttribute.packetType.NAKPKG
                || type == PacketAttribute.packetType.RETRANS;
    }

    private int payloadLength(HonData honData) {
        return honData.getData() == null ? 0 : honData.getData().length;
    }

    private long packetRate(long packets, long elapsedNanos) {
        return Math.round(packets * 1_000_000_000.0 / elapsedNanos);
    }

    private double bitRate(long bytes, long elapsedNanos) {
        return bytes * 8_000.0 / elapsedNanos;
    }

    private void resetCounters() {
        tunPackets.set(0);
        tunBytes.set(0);
        noPathPackets.set(0);
        wifi.reset();
        lte.reset();
    }

    private static class PathCounters {
        final AtomicLong enqueuedPackets = new AtomicLong();
        final AtomicLong enqueuedPayloadBytes = new AtomicLong();
        final AtomicLong retransmissionPackets = new AtomicLong();
        final AtomicLong sentPackets = new AtomicLong();
        final AtomicLong sentPayloadBytes = new AtomicLong();
        final AtomicLong sentWireBytes = new AtomicLong();
        final AtomicLong sendFailures = new AtomicLong();

        PathSnapshot snapshotAndReset() {
            return new PathSnapshot(
                    enqueuedPackets.getAndSet(0),
                    enqueuedPayloadBytes.getAndSet(0),
                    retransmissionPackets.getAndSet(0),
                    sentPackets.getAndSet(0),
                    sentPayloadBytes.getAndSet(0),
                    sentWireBytes.getAndSet(0),
                    sendFailures.getAndSet(0)
            );
        }

        void reset() {
            enqueuedPackets.set(0);
            enqueuedPayloadBytes.set(0);
            retransmissionPackets.set(0);
            sentPackets.set(0);
            sentPayloadBytes.set(0);
            sentWireBytes.set(0);
            sendFailures.set(0);
        }
    }

    private static class PathSnapshot {
        final long enqueuedPackets;
        final long enqueuedPayloadBytes;
        final long retransmissionPackets;
        final long sentPackets;
        final long sentPayloadBytes;
        final long sentWireBytes;
        final long sendFailures;

        PathSnapshot(
                long enqueuedPackets,
                long enqueuedPayloadBytes,
                long retransmissionPackets,
                long sentPackets,
                long sentPayloadBytes,
                long sentWireBytes,
                long sendFailures
        ) {
            this.enqueuedPackets = enqueuedPackets;
            this.enqueuedPayloadBytes = enqueuedPayloadBytes;
            this.retransmissionPackets = retransmissionPackets;
            this.sentPackets = sentPackets;
            this.sentPayloadBytes = sentPayloadBytes;
            this.sentWireBytes = sentWireBytes;
            this.sendFailures = sendFailures;
        }
    }
}
