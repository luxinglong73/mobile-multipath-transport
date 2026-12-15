package com.neu.acceleration.bitmap;

import android.util.Log;

import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Client-side reliability state for Bitmap V2.
 *
 * This class is deliberately independent of the legacy path scheduler.  It
 * owns only V2 admission, acknowledgement, and retransmission state; path
 * selection remains the responsibility of UplinkScheduler.
 */
public final class BitmapTxController {
    private static final String TAG = "BitmapTxController";
    public static final int MAX_IN_FLIGHT = 2048;
    public static final int MAX_RETRIES = 4;
    public static final long INITIAL_RTO_MS = 1000L;
    public static final long MIN_RTO_MS = 200L;
    public static final long MAX_RTO_MS = 3000L;
    public static final int FAST_RECOVERY_REPORTS = 4;
    public static final int MAX_FAST_RECOVERY_PER_ACK = 8;
    public static final long FAST_RECOVERY_MIN_AGE_MS = 250L;

    private static final BitmapTxController INSTANCE = new BitmapTxController();

    private final Semaphore window = new Semaphore(MAX_IN_FLIGHT, true);
    private final Map<Integer, Record> records = new ConcurrentHashMap<>();
    private final Map<Byte, RttEstimator> rttByPath = new ConcurrentHashMap<>();
    private final AtomicInteger nextSeq = new AtomicInteger(1);
    private final AtomicLong sent = new AtomicLong();
    private final AtomicLong acked = new AtomicLong();
    private final AtomicLong retransmitted = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong fastRecovery = new AtomicLong();
    private final ScheduledExecutorService timer = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "bitmap-v2-rto");
        thread.setDaemon(true);
        return thread;
    });

    private volatile boolean running;
    private volatile int connSeq;
    private long generation;

    private BitmapTxController() {
        timer.scheduleAtFixedRate(this::scanTimeouts, 25, 25, TimeUnit.MILLISECONDS);
    }

    public static BitmapTxController getInstance() {
        return INSTANCE;
    }

    public static boolean isBitmapPacket(HonHdr header) {
        return header != null
                && header.getProbeSeq() == BitmapAckCodec.MAGIC
                && header.getPathSeq() == 2;
    }

    public synchronized void start(int connSeq) {
        close();
        this.connSeq = connSeq;
        this.generation++;
        this.nextSeq.set(1);
        this.running = true;
    }

    /** Acquire one of the bounded V2 send slots. This is real backpressure. */
    public void acquire() throws InterruptedException {
        if (!running) {
            throw new InterruptedException("Bitmap V2 controller is not running");
        }
        final long acquiredGeneration;
        synchronized (this) {
            acquiredGeneration = generation;
        }
        window.acquire();
        synchronized (this) {
            if (!running || acquiredGeneration != generation) {
                window.release();
                throw new InterruptedException("Bitmap V2 session changed while acquiring window");
            }
        }
    }

    public void releaseReservation() {
        window.release();
    }

    public int nextDataSeq() {
        int value = nextSeq.getAndIncrement();
        if (value <= 0 || value == Integer.MAX_VALUE) {
            nextSeq.decrementAndGet();
            throw new IllegalStateException("Bitmap V2 data sequence exhausted");
        }
        return value;
    }

    /** Register only after admission has succeeded and before queueing. */
    public void register(HonData packet) {
        if (!running || packet == null || !isBitmapPacket(packet.getHdr())) {
            throw new IllegalArgumentException("Invalid Bitmap V2 packet registration");
        }
        int seq = packet.getHdr().getDataSeq();
        if (seq <= 0 || packet.getHdr().getConnSeq() != connSeq
                || records.putIfAbsent(seq, new Record(packet)) != null) {
            throw new IllegalStateException("Duplicate or invalid Bitmap V2 data sequence: " + seq);
        }
    }

    /** Called by each physical sender only after a complete datagram/frame was sent. */
    public void onSent(HonData packet, boolean complete) {
        if (packet == null || !isBitmapPacket(packet.getHdr())) {
            return;
        }
        Record record = records.get(packet.getHdr().getDataSeq());
        if (record == null) {
            return;
        }
        if (!complete) {
            record.pending = false;
            return;
        }
        long now = System.nanoTime();
        synchronized (record) {
            if (record.firstSentNs == 0) {
                record.firstSentNs = now;
            } else {
                retransmitted.incrementAndGet();
            }
            record.lastSentNs = now;
            record.lastAttemptPath = packet.getHdr().getPathNum();
            record.pending = false;
        }
        sent.incrementAndGet();
    }

    /** A socket failure leaves the record in-flight for the RTO scanner. */
    public void onSendFailure(HonData packet) {
        if (packet == null || !isBitmapPacket(packet.getHdr())) {
            return;
        }
        Record record = records.get(packet.getHdr().getDataSeq());
        if (record != null) {
            synchronized (record) {
                record.pending = false;
                record.lastAttemptPath = packet.getHdr().getPathNum();
                record.lastFailureNs = System.nanoTime();
            }
        }
    }

    /** Cancel a registered packet when queue admission fails after registration. */
    public void cancel(HonData packet) {
        if (packet == null) {
            return;
        }
        Record record = records.remove(packet.getHdr().getDataSeq());
        if (record != null) {
            window.release();
        }
    }

    /** Consume only positive bitmap bits or a non-zero echo sequence. */
    public int onAck(HonData ackPacket) {
        if (ackPacket == null || !isBitmapPacket(ackPacket.getHdr())
                || ackPacket.getHdr().getConnSeq() != connSeq) {
            return 0;
        }
        final BitmapAckCodec.Ack ack;
        try {
            ack = BitmapAckCodec.decode(ackPacket.getData());
        } catch (IllegalArgumentException malformed) {
            Log.w(TAG, "Ignoring malformed Bitmap V2 ACK", malformed);
            return 0;
        }
        if (!ack.isEndToEnd() || ack.isLocalD2d()) {
            return 0;
        }
        int count = 0;
        for (Record record : records.values()) {
            if (ack.acknowledges(record.packet.getHdr().getDataSeq())
                    && completeAck(record.packet.getHdr().getDataSeq(), record, ack)) {
                count++;
            }
        }
        scheduleFastRecovery(ack);
        return count;
    }

    /**
     * Treat repeated zero bits as SACK-style loss evidence. Packets that have
     * already fallen below the rotating bitmap are stronger evidence and can
     * be recovered after one advancing report. Recovery is capped per ACK to
     * avoid a duplicate burst when several ACKs arrive together.
     */
    private void scheduleFastRecovery(BitmapAckCodec.Ack ack) {
        if (ack.largestReceived <= 0) {
            return;
        }
        List<Record> ordered = new ArrayList<>(records.values());
        ordered.sort(Comparator.comparingInt(record -> record.packet.getHdr().getDataSeq()));
        long now = System.nanoTime();
        int queued = 0;
        for (Record record : ordered) {
            if (queued >= MAX_FAST_RECOVERY_PER_ACK) {
                break;
            }
            int seq = record.packet.getHdr().getDataSeq();
            if (seq > ack.largestReceived || ack.acknowledges(seq)) {
                continue;
            }
            boolean belowBitmap = seq < ack.windowBase;
            HonData retry = null;
            synchronized (record) {
                if (record.pending || record.firstSentNs == 0 || record.retryCount >= MAX_RETRIES
                        || ack.largestReceived <= record.lastGapLargest) {
                    continue;
                }
                record.lastGapLargest = ack.largestReceived;
                record.gapReports++;
                int requiredReports = belowBitmap ? 1 : FAST_RECOVERY_REPORTS;
                long ageNs = now - record.lastSentNs;
                // Bitmap reports are global across paths. A zero bit can mean
                // ordinary LTE/D2D reordering, not loss. Wait for a
                // path-specific fraction of the RTO before moving the packet
                // to another path; the previous fixed 60 ms guard generated
                // large cross-path duplicate bursts in the capture.
                long pathRtoMs = rtoFor(record.lastAttemptPath, record.retryCount);
                long recoveryGuardMs = Math.max(FAST_RECOVERY_MIN_AGE_MS, pathRtoMs / 2L);
                if (record.gapReports < requiredReports
                        || ageNs < TimeUnit.MILLISECONDS.toNanos(recoveryGuardMs)) {
                    continue;
                }
                record.retryCount++;
                record.everRetransmitted = true;
                record.pending = true;
                record.gapReports = 0;
                byte recoveryPath = UplinkScheduler.getInstance()
                        .getRecoveryPath(record.lastAttemptPath);
                retry = copyForPath(record.packet, recoveryPath);
            }
            try {
                Uplink.getInstance().sendRetransmission(retry);
                fastRecovery.incrementAndGet();
                queued++;
            } catch (RuntimeException enqueueFailure) {
                synchronized (record) {
                    record.pending = false;
                }
                Log.w(TAG, "Bitmap V2 fast recovery enqueue failed", enqueueFailure);
            }
        }
    }

    private boolean completeAck(int seq, Record record, BitmapAckCodec.Ack ack) {
        if (!records.remove(seq, record)) {
            return false;
        }
        long now = System.nanoTime();
        synchronized (record) {
            // Only echoSeq is a valid RTT sample. Bitmap bits may have been
            // delayed or cumulatively generated after a retransmission.
            if (seq == ack.echoSeq && !record.everRetransmitted && record.firstSentNs > 0) {
                long elapsedMicros = TimeUnit.NANOSECONDS.toMicros(now - record.firstSentNs);
                long sampleMicros = Math.max(1000L, elapsedMicros - Math.max(0, ack.ackDelayMicros));
                rttByPath.computeIfAbsent(record.originalPath, ignored -> new RttEstimator())
                        .sample(Math.max(1L, sampleMicros / 1000L));
            }
        }
        acked.incrementAndGet();
        // A single bitmap can confirm packets that originally left on several
        // paths. Preserve the existing scheduler by releasing each packet on
        // its original path, never on the ACK's return path.
        UplinkScheduler.getInstance().handleAck(record.originalPath);
        window.release();
        return true;
    }

    private void scanTimeouts() {
        if (!running) {
            return;
        }
        long now = System.nanoTime();
        for (Record record : records.values()) {
            synchronized (record) {
                if (record.pending) {
                    continue;
                }
                long rtoNs = TimeUnit.MILLISECONDS.toNanos(rtoFor(record.lastAttemptPath, record.retryCount));
                long timeoutOrigin = record.firstSentNs == 0 ? record.lastFailureNs : record.lastSentNs;
                if (timeoutOrigin == 0 || now - timeoutOrigin < rtoNs) {
                    continue;
                }
                if (record.retryCount >= MAX_RETRIES) {
                    fail(record);
                    continue;
                }
                record.retryCount++;
                record.everRetransmitted = true;
                record.pending = true;
            }
            try {
                // Keep the sequence but reinject through another healthy path
                // when possible; retrying the same congested queue reproduced
                // multi-second gaps in the experiment capture.
                byte recoveryPath = UplinkScheduler.getInstance()
                        .getRecoveryPath(record.lastAttemptPath);
                Uplink.getInstance().sendRetransmission(copyForPath(record.packet, recoveryPath));
            } catch (RuntimeException enqueueFailure) {
                synchronized (record) {
                    record.pending = false;
                }
                Log.w(TAG, "Bitmap V2 retransmission enqueue failed", enqueueFailure);
            }
        }
    }

    private HonData copyForPath(HonData packet, byte path) {
        HonHdr source = packet.getHdr();
        HonHdr header = new HonHdr(source.getType(), path, source.getProbeSeq(),
                source.getPathSeq(), source.getDataSeq(), source.getConnSeq(), source.getGroupId());
        header.setTimeStamp(source.getTimeStamp());
        return new HonData(header, packet.getData());
    }

    private void fail(Record record) {
        if (!records.remove(record.packet.getHdr().getDataSeq(), record)) {
            return;
        }
        failed.incrementAndGet();
        window.release();
        UplinkScheduler.getInstance().handleTerminalFailure(record.originalPath);
        Log.w(TAG, "Bitmap V2 terminal failure, seq=" + record.packet.getHdr().getDataSeq()
                + ", path=" + HonHdr.getPathName(record.originalPath));
    }

    private long rtoFor(byte path, int retries) {
        long base = rttByPath.containsKey(path) ? rttByPath.get(path).rtoMs() : INITIAL_RTO_MS;
        long multiplier = 1L << Math.min(retries, 2);
        return Math.min(MAX_RTO_MS, Math.max(MIN_RTO_MS, base * multiplier));
    }

    public String getStatsSummary() {
        StringBuilder result = new StringBuilder("Bitmap V2: outstanding=")
                .append(records.size()).append("/" ).append(MAX_IN_FLIGHT)
                .append(", sent=").append(sent.get())
                .append(", acked=").append(acked.get())
                .append(", retrans=").append(retransmitted.get())
                .append(", fastRecovery=").append(fastRecovery.get())
                .append(", failed=").append(failed.get());
        for (byte path : new byte[]{HonHdr.PATH_WIFI, HonHdr.PATH_LTE,
                HonHdr.PATH_D2D_1, HonHdr.PATH_D2D_2}) {
            result.append(" ").append(HonHdr.getPathName(path)).append("Rto=")
                    .append(rtoFor(path, 0)).append("ms");
        }
        return result.toString();
    }

    public int getOutstanding() {
        return records.size();
    }

    public long getSentCount() {
        return sent.get();
    }

    public long getAckedCount() {
        return acked.get();
    }

    public long getRetransmittedCount() {
        return retransmitted.get();
    }

    public long getFailedCount() {
        return failed.get();
    }

    public long getFastRecoveryCount() {
        return fastRecovery.get();
    }

    public synchronized void close() {
        running = false;
        generation++;
        records.clear();
        // Normalize permits even if a caller was interrupted between acquire
        // and register. Generation checks make a stale waiter return safely.
        window.drainPermits();
        window.release(MAX_IN_FLIGHT);
        connSeq = 0;
        rttByPath.clear();
        sent.set(0);
        acked.set(0);
        retransmitted.set(0);
        failed.set(0);
        fastRecovery.set(0);
    }

    private static final class Record {
        private final HonData packet;
        private final byte originalPath;
        private long firstSentNs;
        private long lastSentNs;
        private long lastFailureNs;
        private int retryCount;
        private boolean everRetransmitted;
        private boolean pending;
        private byte lastAttemptPath;
        private int lastGapLargest;
        private int gapReports;

        private Record(HonData packet) {
            this.packet = packet;
            this.originalPath = packet.getHdr().getPathNum();
            this.lastAttemptPath = this.originalPath;
        }
    }

    private static final class RttEstimator {
        private double srttMs;
        private double rttvarMs;

        synchronized void sample(long sampleMs) {
            if (sampleMs <= 0) {
                return;
            }
            if (srttMs == 0) {
                srttMs = sampleMs;
                rttvarMs = sampleMs / 2.0;
            } else {
                rttvarMs = 0.75 * rttvarMs + 0.25 * Math.abs(srttMs - sampleMs);
                srttMs = 0.875 * srttMs + 0.125 * sampleMs;
            }
        }

        synchronized long rtoMs() {
            return Math.round(Math.max(MIN_RTO_MS, Math.min(MAX_RTO_MS,
                    srttMs + 4.0 * rttvarMs)));
        }
    }
}
