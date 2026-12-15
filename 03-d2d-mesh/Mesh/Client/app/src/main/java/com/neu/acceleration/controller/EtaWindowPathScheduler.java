package com.neu.acceleration.controller;

import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * ETA path planner with a small rolling planning window.
 *
 * <p>The planner snapshots the real byte backlog at the beginning of every
 * window. Each subsequent assignment updates only the virtual copy, which is
 * mathematically equivalent to planning the complete ordered window at once
 * but does not add a batching delay to the VPN reader.</p>
 */
public final class EtaWindowPathScheduler {
    public static final int WINDOW_SIZE = 8;
    public static final double DEFAULT_RATE_BYTES_PER_SECOND = 512.0 * 1024.0;
    public static final double DEFAULT_RTT_MS = 120.0;

    private static final double MIN_RATE_BYTES_PER_SECOND = 64.0 * 1024.0;
    private static final double MAX_RATE_BYTES_PER_SECOND = 100.0 * 1024.0 * 1024.0;
    private static final double RATE_ALPHA = 0.20;
    private static final double RTT_ALPHA = 0.125;
    private static final long RATE_SAMPLE_MIN_NS = 100_000_000L;
    private static final long PACKET_STATE_TIMEOUT_NS = 10_000_000_000L;

    interface NanoClock {
        long nanoTime();
    }

    private final NanoClock clock;
    private final Map<Byte, PathState> states = new HashMap<>();
    private final Map<Integer, PacketRecord> packets = new HashMap<>();
    private final Map<Byte, Long> virtualBacklogBytes = new HashMap<>();
    private int plannedInWindow;

    public EtaWindowPathScheduler() {
        this(System::nanoTime);
    }

    EtaWindowPathScheduler(NanoClock clock) {
        this.clock = clock;
    }

    public synchronized byte selectPath(int packetBytes, List<Byte> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            throw new IllegalArgumentException("At least one ETA path candidate is required");
        }
        int bytes = Math.max(1, packetBytes);
        long now = clock.nanoTime();
        pruneExpiredPackets(now);

        if (plannedInWindow == 0) {
            virtualBacklogBytes.clear();
            for (byte path : candidates) {
                virtualBacklogBytes.put(path, state(path).totalBacklogBytes());
            }
        }

        byte bestPath = candidates.get(0);
        double bestEtaMs = Double.MAX_VALUE;
        for (byte path : candidates) {
            PathState pathState = state(path);
            long virtualQueue = virtualBacklogBytes.containsKey(path)
                    ? virtualBacklogBytes.get(path) : pathState.totalBacklogBytes();
            double etaMs = ((virtualQueue + (double) bytes)
                    / Math.max(MIN_RATE_BYTES_PER_SECOND, pathState.rateBytesPerSecond)) * 1000.0
                    + pathState.rttMs / 2.0;
            if (etaMs < bestEtaMs) {
                bestEtaMs = etaMs;
                bestPath = path;
            }
        }

        virtualBacklogBytes.put(bestPath,
                virtualBacklogBytes.getOrDefault(bestPath, state(bestPath).totalBacklogBytes()) + bytes);
        PathState selected = state(bestPath);
        selected.lastEtaMs = bestEtaMs;
        selected.assignmentCount++;
        selected.lastAssignedNs = now;
        plannedInWindow = (plannedInWindow + 1) % WINDOW_SIZE;
        return bestPath;
    }

    /** Register a packet only after it has entered the selected physical queue. */
    public synchronized void onPacketQueued(byte path, int dataSeq, int packetBytes) {
        long now = clock.nanoTime();
        int bytes = Math.max(1, packetBytes);
        PacketRecord previous = packets.remove(dataSeq);
        if (previous != null) {
            releaseRecord(previous);
        }
        PathState pathState = state(path);
        pathState.queuedBytes += bytes;
        packets.put(dataSeq, new PacketRecord(path, bytes, now));
    }

    /** Move a packet from the application queue into end-to-end flight. */
    public synchronized void onPacketSent(byte path, int dataSeq, int packetBytes) {
        long now = clock.nanoTime();
        PacketRecord record = packets.get(dataSeq);
        if (record == null) {
            record = new PacketRecord(path, Math.max(1, packetBytes), now);
            packets.put(dataSeq, record);
            state(path).queuedBytes += record.bytes;
        }
        if (record.sentNs != 0L) {
            return;
        }
        PathState pathState = state(record.path);
        pathState.queuedBytes = Math.max(0L, pathState.queuedBytes - record.bytes);
        pathState.inflightBytes += record.bytes;
        record.sentNs = now;
        if (pathState.rateWindowStartNs == 0L) {
            pathState.rateWindowStartNs = now;
        }
    }

    public synchronized void onPacketSendFailed(byte path, int dataSeq, int packetBytes) {
        PacketRecord record = packets.remove(dataSeq);
        if (record != null) {
            releaseRecord(record);
            return;
        }
        PathState pathState = state(path);
        pathState.queuedBytes = Math.max(0L,
                pathState.queuedBytes - Math.max(1, packetBytes));
    }

    /** Consume only the proxy's legacy end-to-end ACK. */
    public synchronized void onEndToEndAck(byte ackPath, int dataSeq) {
        long now = clock.nanoTime();
        PacketRecord record = packets.remove(dataSeq);
        if (record == null) {
            return;
        }
        PathState pathState = state(record.path);
        long sampleStart;
        if (record.sentNs == 0L) {
            pathState.queuedBytes = Math.max(0L, pathState.queuedBytes - record.bytes);
            sampleStart = record.queuedNs;
        } else {
            pathState.inflightBytes = Math.max(0L, pathState.inflightBytes - record.bytes);
            sampleStart = record.sentNs;
        }

        if (sampleStart > 0L && now > sampleStart) {
            double sampleRttMs = (now - sampleStart) / 1_000_000.0;
            pathState.rttMs = pathState.hasRttSample
                    ? ewma(pathState.rttMs, sampleRttMs, RTT_ALPHA) : sampleRttMs;
            pathState.hasRttSample = true;
        }

        pathState.rateWindowBytes += record.bytes;
        if (pathState.rateWindowStartNs == 0L) {
            pathState.rateWindowStartNs = sampleStart > 0L ? sampleStart : now;
        }
        long elapsedNs = now - pathState.rateWindowStartNs;
        if (elapsedNs >= RATE_SAMPLE_MIN_NS) {
            double sampleRate = pathState.rateWindowBytes * 1_000_000_000.0 / elapsedNs;
            sampleRate = clamp(sampleRate, MIN_RATE_BYTES_PER_SECOND,
                    MAX_RATE_BYTES_PER_SECOND);
            pathState.rateBytesPerSecond = pathState.hasRateSample
                    ? ewma(pathState.rateBytesPerSecond, sampleRate, RATE_ALPHA) : sampleRate;
            pathState.hasRateSample = true;
            pathState.rateWindowBytes = 0L;
            pathState.rateWindowStartNs = now;
        }
        pathState.ackCount++;
        pathState.lastAckNs = now;
    }

    public synchronized Snapshot snapshot(byte path) {
        PathState value = state(path);
        return new Snapshot(value.rateBytesPerSecond, value.rttMs,
                value.queuedBytes, value.inflightBytes, value.lastEtaMs,
                value.assignmentCount, value.ackCount);
    }

    public synchronized void reset() {
        states.clear();
        packets.clear();
        virtualBacklogBytes.clear();
        plannedInWindow = 0;
    }

    private void pruneExpiredPackets(long now) {
        Iterator<PacketRecord> iterator = packets.values().iterator();
        while (iterator.hasNext()) {
            PacketRecord record = iterator.next();
            long origin = record.sentNs == 0L ? record.queuedNs : record.sentNs;
            if (origin > 0L && now - origin > PACKET_STATE_TIMEOUT_NS) {
                releaseRecord(record);
                iterator.remove();
            }
        }
    }

    private void releaseRecord(PacketRecord record) {
        PathState pathState = state(record.path);
        if (record.sentNs == 0L) {
            pathState.queuedBytes = Math.max(0L, pathState.queuedBytes - record.bytes);
        } else {
            pathState.inflightBytes = Math.max(0L, pathState.inflightBytes - record.bytes);
        }
    }

    private PathState state(byte path) {
        PathState current = states.get(path);
        if (current == null) {
            current = new PathState();
            states.put(path, current);
        }
        return current;
    }

    private static double ewma(double previous, double sample, double alpha) {
        return previous * (1.0 - alpha) + sample * alpha;
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }

    private static final class PacketRecord {
        private final byte path;
        private final int bytes;
        private final long queuedNs;
        private long sentNs;

        private PacketRecord(byte path, int bytes, long queuedNs) {
            this.path = path;
            this.bytes = bytes;
            this.queuedNs = queuedNs;
        }
    }

    private static final class PathState {
        private long queuedBytes;
        private long inflightBytes;
        private double rateBytesPerSecond = DEFAULT_RATE_BYTES_PER_SECOND;
        private double rttMs = DEFAULT_RTT_MS;
        private boolean hasRateSample;
        private boolean hasRttSample;
        private long rateWindowBytes;
        private long rateWindowStartNs;
        private long lastAckNs;
        private long lastAssignedNs;
        private long assignmentCount;
        private long ackCount;
        private double lastEtaMs;

        private long totalBacklogBytes() {
            return queuedBytes + inflightBytes;
        }
    }

    public static final class Snapshot {
        public final double rateBytesPerSecond;
        public final double rttMs;
        public final long queuedBytes;
        public final long inflightBytes;
        public final double lastEtaMs;
        public final long assignmentCount;
        public final long ackCount;

        private Snapshot(double rateBytesPerSecond, double rttMs, long queuedBytes,
                         long inflightBytes, double lastEtaMs,
                         long assignmentCount, long ackCount) {
            this.rateBytesPerSecond = rateBytesPerSecond;
            this.rttMs = rttMs;
            this.queuedBytes = queuedBytes;
            this.inflightBytes = inflightBytes;
            this.lastEtaMs = lastEtaMs;
            this.assignmentCount = assignmentCount;
            this.ackCount = ackCount;
        }
    }
}
