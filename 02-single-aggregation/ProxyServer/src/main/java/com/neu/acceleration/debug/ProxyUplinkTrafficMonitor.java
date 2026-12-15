package com.neu.acceleration.debug;

import com.neu.acceleration.thread.UplinkTunWriter;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.MappingTable;
import com.neu.entities.PacketAttribute;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 代理端上行链路按秒聚合统计，避免逐包日志影响吞吐。
 */
public class ProxyUplinkTrafficMonitor {
    private static final String TAG = "Proxy_Uplink_Rate";
    private static final ProxyUplinkTrafficMonitor INSTANCE = new ProxyUplinkTrafficMonitor();

    private final PathCounters wifi = new PathCounters();
    private final PathCounters lte = new PathCounters();
    private final AtomicLong reorderAcceptedPackets = new AtomicLong();
    private final AtomicLong reorderAcceptedBytes = new AtomicLong();
    private final AtomicLong reorderDeliveredPackets = new AtomicLong();
    private final AtomicLong reorderDeliveredBytes = new AtomicLong();
    private final AtomicLong reorderWaitingPackets = new AtomicLong();
    private final AtomicLong reorderDiscardedPackets = new AtomicLong();
    private final AtomicLong tunSubmittedPackets = new AtomicLong();
    private final AtomicLong tunSubmittedBytes = new AtomicLong();
    private final AtomicLong tunWrittenPackets = new AtomicLong();
    private final AtomicLong tunWrittenBytes = new AtomicLong();
    private final AtomicLong tunWriteFailures = new AtomicLong();
    private final AtomicLong directTunWrittenPackets = new AtomicLong();
    private final AtomicLong directTunWrittenBytes = new AtomicLong();
    private final AtomicLong directTunWriteFailures = new AtomicLong();
    private final ScheduledExecutorService reporter;

    private ScheduledFuture<?> reportTask;
    private volatile long lastReportNanos;

    private ProxyUplinkTrafficMonitor() {
        reporter = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "proxy-uplink-rate-reporter");
            thread.setDaemon(true);
            return thread;
        });
    }

    public static ProxyUplinkTrafficMonitor getInstance() {
        return INSTANCE;
    }

    public synchronized void start() {
        if (!Output.showUplinkRate
                || (reportTask != null && !reportTask.isCancelled() && !reportTask.isDone())) {
            return;
        }
        resetIntervalCounters();
        reorderWaitingPackets.set(0);
        lastReportNanos = System.nanoTime();
        reportTask = reporter.scheduleAtFixedRate(
                this::reportSafely,
                1,
                1,
                TimeUnit.SECONDS
        );
    }

    public void recordReceive(byte pathNum, HonData honData, int wireBytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        PathCounters counters = counters(pathNum);
        counters.receivedPackets.incrementAndGet();
        counters.receivedWireBytes.addAndGet(Math.max(0, wireBytes));

        PacketAttribute.packetType type = honData.getHdr().getType();
        if (type == PacketAttribute.packetType.RETRANS) {
            counters.retransmissionPackets.incrementAndGet();
        } else if (type == PacketAttribute.packetType.DATAPKG
                || type == PacketAttribute.packetType.NAKPKG
                || type == PacketAttribute.packetType.FIN) {
            counters.originalPackets.incrementAndGet();
        } else {
            counters.controlPackets.incrementAndGet();
        }
    }

    public void recordAckSent(byte pathNum, int bytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        PathCounters counters = counters(pathNum);
        counters.ackSentPackets.incrementAndGet();
        counters.ackSentBytes.addAndGet(Math.max(0, bytes));
    }

    public void recordAckFailure(byte pathNum) {
        if (Output.showUplinkRate) {
            counters(pathNum).ackFailures.incrementAndGet();
        }
    }

    public void recordAccepted(byte pathNum, int bytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        PathCounters counters = counters(pathNum);
        counters.acceptedPackets.incrementAndGet();
        counters.acceptedBytes.addAndGet(Math.max(0, bytes));
    }

    public void recordDuplicate(byte pathNum) {
        if (Output.showUplinkRate) {
            counters(pathNum).duplicatePackets.incrementAndGet();
        }
    }

    public void recordMappingBypass(byte pathNum) {
        if (Output.showUplinkRate) {
            counters(pathNum).mappingBypassPackets.incrementAndGet();
        }
    }

    public void recordReorderAccepted(int bytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        reorderAcceptedPackets.incrementAndGet();
        reorderAcceptedBytes.addAndGet(Math.max(0, bytes));
        reorderWaitingPackets.incrementAndGet();
    }

    public void recordReorderDelivered(int bytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        reorderDeliveredPackets.incrementAndGet();
        reorderDeliveredBytes.addAndGet(Math.max(0, bytes));
        reorderWaitingPackets.updateAndGet(value -> Math.max(0, value - 1));
    }

    public void recordReorderDiscarded(int packets) {
        if (!Output.showUplinkRate || packets <= 0) {
            return;
        }
        reorderDiscardedPackets.addAndGet(packets);
        reorderWaitingPackets.updateAndGet(value -> Math.max(0, value - packets));
    }

    public void recordTunSubmitted(int bytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        tunSubmittedPackets.incrementAndGet();
        tunSubmittedBytes.addAndGet(Math.max(0, bytes));
    }

    public void recordTunWritten(int bytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        tunWrittenPackets.incrementAndGet();
        tunWrittenBytes.addAndGet(Math.max(0, bytes));
    }

    public void recordTunWriteFailure() {
        if (Output.showUplinkRate) {
            tunWriteFailures.incrementAndGet();
        }
    }

    public void recordDirectTunWritten(int bytes) {
        if (!Output.showUplinkRate) {
            return;
        }
        directTunWrittenPackets.incrementAndGet();
        directTunWrittenBytes.addAndGet(Math.max(0, bytes));
    }

    public void recordDirectTunWriteFailure() {
        if (Output.showUplinkRate) {
            directTunWriteFailures.incrementAndGet();
        }
    }

    private void reportSafely() {
        try {
            report();
        } catch (RuntimeException e) {
            System.err.println(TAG + " 统计失败: " + e.getMessage());
        }
    }

    private void report() {
        long now = System.nanoTime();
        long elapsedNanos = now - lastReportNanos;
        lastReportNanos = now;
        if (elapsedNanos <= 0) {
            return;
        }

        PathSnapshot wifiSnapshot = wifi.snapshotAndReset();
        PathSnapshot lteSnapshot = lte.snapshotAndReset();
        long currentReorderAcceptedPackets = reorderAcceptedPackets.getAndSet(0);
        long currentReorderAcceptedBytes = reorderAcceptedBytes.getAndSet(0);
        long currentReorderDeliveredPackets = reorderDeliveredPackets.getAndSet(0);
        long currentReorderDeliveredBytes = reorderDeliveredBytes.getAndSet(0);
        long currentReorderDiscardedPackets = reorderDiscardedPackets.getAndSet(0);
        long currentTunSubmittedPackets = tunSubmittedPackets.getAndSet(0);
        long currentTunSubmittedBytes = tunSubmittedBytes.getAndSet(0);
        long currentTunWrittenPackets = tunWrittenPackets.getAndSet(0);
        long currentTunWrittenBytes = tunWrittenBytes.getAndSet(0);
        long currentTunWriteFailures = tunWriteFailures.getAndSet(0);
        long currentDirectTunWrittenPackets = directTunWrittenPackets.getAndSet(0);
        long currentDirectTunWrittenBytes = directTunWrittenBytes.getAndSet(0);
        long currentDirectTunWriteFailures = directTunWriteFailures.getAndSet(0);

        String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US)
                .format(new Date());
        String message = String.format(
                Locale.US,
                "%s %s | UDP接收 wifi=%d包/s %.2fMbit/s 原始/重传/控制=%d/%d/%d "
                        + "lte=%d包/s %.2fMbit/s 原始/重传/控制=%d/%d/%d | "
                        + "ACK发送 wifi=%d包/s fail=%d lte=%d包/s fail=%d | "
                        + "去重通过 wifi=%d包/s %.2fMbit/s lte=%d包/s %.2fMbit/s "
                        + "重复(wifi/lte)=%d/%d 映射旁路(wifi/lte)=%d/%d | "
                        + "重排进入=%d包/s %.2fMbit/s 释放=%d包/s %.2fMbit/s "
                        + "等待=%d 丢弃=%d | "
                        + "TUN提交=%d包/s %.2fMbit/s 写入=%d包/s %.2fMbit/s fail=%d "
                        + "直写=%d包/s %.2fMbit/s fail=%d 队列=%d 映射数=%d",
                timestamp,
                TAG,
                packetRate(wifiSnapshot.receivedPackets, elapsedNanos),
                bitRate(wifiSnapshot.receivedWireBytes, elapsedNanos),
                wifiSnapshot.originalPackets,
                wifiSnapshot.retransmissionPackets,
                wifiSnapshot.controlPackets,
                packetRate(lteSnapshot.receivedPackets, elapsedNanos),
                bitRate(lteSnapshot.receivedWireBytes, elapsedNanos),
                lteSnapshot.originalPackets,
                lteSnapshot.retransmissionPackets,
                lteSnapshot.controlPackets,
                packetRate(wifiSnapshot.ackSentPackets, elapsedNanos),
                wifiSnapshot.ackFailures,
                packetRate(lteSnapshot.ackSentPackets, elapsedNanos),
                lteSnapshot.ackFailures,
                packetRate(wifiSnapshot.acceptedPackets, elapsedNanos),
                bitRate(wifiSnapshot.acceptedBytes, elapsedNanos),
                packetRate(lteSnapshot.acceptedPackets, elapsedNanos),
                bitRate(lteSnapshot.acceptedBytes, elapsedNanos),
                wifiSnapshot.duplicatePackets,
                lteSnapshot.duplicatePackets,
                wifiSnapshot.mappingBypassPackets,
                lteSnapshot.mappingBypassPackets,
                packetRate(currentReorderAcceptedPackets, elapsedNanos),
                bitRate(currentReorderAcceptedBytes, elapsedNanos),
                packetRate(currentReorderDeliveredPackets, elapsedNanos),
                bitRate(currentReorderDeliveredBytes, elapsedNanos),
                reorderWaitingPackets.get(),
                currentReorderDiscardedPackets,
                packetRate(currentTunSubmittedPackets, elapsedNanos),
                bitRate(currentTunSubmittedBytes, elapsedNanos),
                packetRate(currentTunWrittenPackets, elapsedNanos),
                bitRate(currentTunWrittenBytes, elapsedNanos),
                currentTunWriteFailures,
                packetRate(currentDirectTunWrittenPackets, elapsedNanos),
                bitRate(currentDirectTunWrittenBytes, elapsedNanos),
                currentDirectTunWriteFailures,
                UplinkTunWriter.getInstance().getQueueSize(),
                MappingTable.getMappingCount()
        );
        System.out.println(message);
    }

    private PathCounters counters(byte pathNum) {
        return pathNum == HonHdr.PATH_WIFI ? wifi : lte;
    }

    private long packetRate(long packets, long elapsedNanos) {
        return Math.round(packets * 1_000_000_000.0 / elapsedNanos);
    }

    private double bitRate(long bytes, long elapsedNanos) {
        return bytes * 8_000.0 / elapsedNanos;
    }

    private void resetIntervalCounters() {
        wifi.reset();
        lte.reset();
        reorderAcceptedPackets.set(0);
        reorderAcceptedBytes.set(0);
        reorderDeliveredPackets.set(0);
        reorderDeliveredBytes.set(0);
        reorderDiscardedPackets.set(0);
        tunSubmittedPackets.set(0);
        tunSubmittedBytes.set(0);
        tunWrittenPackets.set(0);
        tunWrittenBytes.set(0);
        tunWriteFailures.set(0);
        directTunWrittenPackets.set(0);
        directTunWrittenBytes.set(0);
        directTunWriteFailures.set(0);
    }

    private static class PathCounters {
        final AtomicLong receivedPackets = new AtomicLong();
        final AtomicLong receivedWireBytes = new AtomicLong();
        final AtomicLong originalPackets = new AtomicLong();
        final AtomicLong retransmissionPackets = new AtomicLong();
        final AtomicLong controlPackets = new AtomicLong();
        final AtomicLong ackSentPackets = new AtomicLong();
        final AtomicLong ackSentBytes = new AtomicLong();
        final AtomicLong ackFailures = new AtomicLong();
        final AtomicLong acceptedPackets = new AtomicLong();
        final AtomicLong acceptedBytes = new AtomicLong();
        final AtomicLong duplicatePackets = new AtomicLong();
        final AtomicLong mappingBypassPackets = new AtomicLong();

        PathSnapshot snapshotAndReset() {
            return new PathSnapshot(
                    receivedPackets.getAndSet(0),
                    receivedWireBytes.getAndSet(0),
                    originalPackets.getAndSet(0),
                    retransmissionPackets.getAndSet(0),
                    controlPackets.getAndSet(0),
                    ackSentPackets.getAndSet(0),
                    ackSentBytes.getAndSet(0),
                    ackFailures.getAndSet(0),
                    acceptedPackets.getAndSet(0),
                    acceptedBytes.getAndSet(0),
                    duplicatePackets.getAndSet(0),
                    mappingBypassPackets.getAndSet(0)
            );
        }

        void reset() {
            receivedPackets.set(0);
            receivedWireBytes.set(0);
            originalPackets.set(0);
            retransmissionPackets.set(0);
            controlPackets.set(0);
            ackSentPackets.set(0);
            ackSentBytes.set(0);
            ackFailures.set(0);
            acceptedPackets.set(0);
            acceptedBytes.set(0);
            duplicatePackets.set(0);
            mappingBypassPackets.set(0);
        }
    }

    private static class PathSnapshot {
        final long receivedPackets;
        final long receivedWireBytes;
        final long originalPackets;
        final long retransmissionPackets;
        final long controlPackets;
        final long ackSentPackets;
        final long ackSentBytes;
        final long ackFailures;
        final long acceptedPackets;
        final long acceptedBytes;
        final long duplicatePackets;
        final long mappingBypassPackets;

        PathSnapshot(
                long receivedPackets,
                long receivedWireBytes,
                long originalPackets,
                long retransmissionPackets,
                long controlPackets,
                long ackSentPackets,
                long ackSentBytes,
                long ackFailures,
                long acceptedPackets,
                long acceptedBytes,
                long duplicatePackets,
                long mappingBypassPackets
        ) {
            this.receivedPackets = receivedPackets;
            this.receivedWireBytes = receivedWireBytes;
            this.originalPackets = originalPackets;
            this.retransmissionPackets = retransmissionPackets;
            this.controlPackets = controlPackets;
            this.ackSentPackets = ackSentPackets;
            this.ackSentBytes = ackSentBytes;
            this.ackFailures = ackFailures;
            this.acceptedPackets = acceptedPackets;
            this.acceptedBytes = acceptedBytes;
            this.duplicatePackets = duplicatePackets;
            this.mappingBypassPackets = mappingBypassPackets;
        }
    }
}
