package com.neu.acceleration.controller;

import android.util.Log;
import com.neu.entities.HonHdr;
import com.neu.entities.MyClientSocket;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicInteger;

public class UplinkScheduler {
    private static final String TAG = "UplinkScheduler";

    public enum Mode {
        AUTO,
        D2D_ONLY,
        D2D_MULTI_ONLY
    }

    public enum Algorithm {
        LEGACY,
        ETA_WINDOW,
        ROUND_ROBIN,
        MRTT
    }

    private static UplinkScheduler instance;

    public int wifiPkgSendCount = 0;
    public int ltePkgSendCount = 0;
    public int d2dPkgSendCount = 0;
    public int d2d2PkgSendCount = 0;

    public AtomicInteger wifiPkgRecvCount = new AtomicInteger(0);
    public AtomicInteger ltePkgRecvCount = new AtomicInteger(0);
    public AtomicInteger d2dPkgRecvCount = new AtomicInteger(0);
    public AtomicInteger d2d2PkgRecvCount = new AtomicInteger(0);

    private int count = -1;
    private int groupIdCount = 0;
    private byte currentPath = HonHdr.PATH_WIFI;
    private byte lastPath = HonHdr.PATH_WIFI;

    private static final int LEGACY_GROUP_SIZE = 32;
    private static final int WIFI_WEIGHT = 4;
    private static final int LTE_WEIGHT = 6;
    private static final int D2D_WEIGHT = 5;
    private static final int MAX_D2D_BACKLOG = 128;
    private static final long D2D_ACK_STALE_MS = 6000;

    private volatile boolean probeD2d, probeD2d2;
    private volatile boolean d2dEnabled = false;
    private volatile boolean d2d2Enabled = false;
    private volatile Mode mode = Mode.AUTO;
    private volatile Algorithm algorithm = Algorithm.LEGACY;
    private volatile long d2dLastEndToEndAckAt;
    private volatile long d2d2LastEndToEndAckAt;
    private final EtaWindowPathScheduler etaScheduler = new EtaWindowPathScheduler();

    private final GroupedPathScheduler groupedScheduler;

    private UplinkScheduler() {
        this(new GroupedPathScheduler());
    }

    UplinkScheduler(GroupedPathScheduler groupedScheduler) {
        this.groupedScheduler = groupedScheduler;
    }

    public static synchronized UplinkScheduler getInstance() {
        if (instance == null) {
            instance = new UplinkScheduler();
        }
        return instance;
    }

    public void setD2dEnabled(boolean enabled) {
        probeD2d = enabled;
        if (enabled && !this.d2dEnabled) {
            d2dLastEndToEndAckAt = System.currentTimeMillis();
        }
        this.d2dEnabled = enabled;
        Log.i(TAG, "D2D path enabled=" + enabled);
    }

    public void setD2d2Enabled(boolean enabled) {
        probeD2d2 = enabled;
        if (enabled && !this.d2d2Enabled) {
            d2d2LastEndToEndAckAt = System.currentTimeMillis();
        }
        this.d2d2Enabled = enabled;
        Log.i(TAG, "D2D2 path enabled=" + enabled);
    }

    public void setLaneAvailable(byte pathNum, boolean available) {
        if (pathNum == HonHdr.PATH_D2D_2) {
            setD2d2Enabled(available);
        } else if (pathNum == HonHdr.PATH_D2D_1) {
            setD2dEnabled(available);
        }
    }

    public int getActiveD2dMask() {
        int mask = 0;
        if (d2dEnabled) {
            mask |= 0x01;
        }
        if (d2d2Enabled) {
            mask |= 0x02;
        }
        return mask;
    }

    public void setD2dMultiEnabled(boolean enabled) {
        setD2dEnabled(enabled);
        setD2d2Enabled(enabled);
        Log.i(TAG, "D2D multi path enabled=" + enabled);
    }

    public boolean isD2dEnabled() {
        return d2dEnabled;
    }

    public boolean isD2d2Enabled() {
        return d2d2Enabled;
    }

    public synchronized void setMode(Mode mode) {
        this.mode = mode == null ? Mode.AUTO : mode;
        if (this.mode == Mode.D2D_ONLY) {
            currentPath = HonHdr.PATH_D2D;
            lastPath = HonHdr.PATH_D2D;
        } else if (this.mode == Mode.D2D_MULTI_ONLY) {
            currentPath = chooseD2dLane();
            lastPath = currentPath;
        }
        Log.i(TAG, "Uplink mode=" + this.mode);
    }

    public Mode getMode() {
        return mode;
    }

    /** Select once before link setup; a running session never changes algorithm. */
    public synchronized void setAlgorithm(Algorithm algorithm) {
        this.algorithm = algorithm == null ? Algorithm.LEGACY : algorithm;
        count = -1;
        groupIdCount = 0;
        currentPath = HonHdr.PATH_WIFI;
        lastPath = HonHdr.PATH_WIFI;
        etaScheduler.reset();
        groupedScheduler.reset();
        Log.i(TAG, "Uplink algorithm=" + this.algorithm);
    }

    public Algorithm getAlgorithm() {
        return algorithm;
    }

    public boolean isD2dOnly() {
        return mode == Mode.D2D_ONLY || mode == Mode.D2D_MULTI_ONLY;
    }

    public boolean isD2dMultiOnly() {
        return mode == Mode.D2D_MULTI_ONLY;
    }

    public synchronized byte getScheduledPath() {
        return getScheduledPath(1);
    }

    /** Select with the algorithm frozen at session start. */
    public synchronized byte getScheduledPath(int packetBytes) {
        refreshD2dHealth();
        if (algorithm == Algorithm.ETA_WINDOW) {
            return selectEtaPath(packetBytes);
        }
        if (algorithm == Algorithm.ROUND_ROBIN || algorithm == Algorithm.MRTT) {
            return selectGroupedPath();
        }
        return selectLegacyPath();
    }



    private byte selectEtaPath(int packetBytes) {
        advanceGroup(EtaWindowPathScheduler.WINDOW_SIZE);

        if (mode == Mode.D2D_ONLY) {
            currentPath = HonHdr.PATH_D2D;
            return currentPath;
        }

        lastPath = currentPath;
        currentPath = etaScheduler.selectPath(packetBytes, getEtaCandidates());
        logEtaSwitch();
        return currentPath;
    }

    /** Both added methods use the existing 32-packet group IDs and wire format. */
    private byte selectGroupedPath() {
        advanceGroup(LEGACY_GROUP_SIZE);
        if (mode == Mode.D2D_ONLY) {
            currentPath = HonHdr.PATH_D2D_1;
            return currentPath;
        }
        if (count == 0 || !isPathAvailable(currentPath)
                || (mode == Mode.D2D_MULTI_ONLY && !HonHdr.isD2dPath(currentPath))) {
            lastPath = currentPath;
            List<Byte> candidates = getEtaCandidates();
            currentPath = algorithm == Algorithm.ROUND_ROBIN
                    ? groupedScheduler.roundRobin(candidates)
                    : groupedScheduler.minimumRtt(candidates);
            Log.i(TAG, algorithm + " group=" + groupIdCount + ", path="
                    + getPathName(currentPath) + ", rttMs="
                    + groupedScheduler.rttMs(currentPath));
        }
        return currentPath;
    }

    /** Original fixed 32-packet grouping and outstanding/weight selection. */
    private byte selectLegacyPath() {
        advanceGroup(LEGACY_GROUP_SIZE);

        if (mode == Mode.D2D_ONLY) {
            currentPath = HonHdr.PATH_D2D;
            return currentPath;
        }

        if (mode == Mode.D2D_MULTI_ONLY) {
            if (count == 0 || !isPathAvailable(currentPath)) {
                currentPath = chooseD2dLane();
            }
            return currentPath;
        }

        if (count == 0 || !isPathAvailable(currentPath)) {
            int wifiPending = wifiPkgSendCount - wifiPkgRecvCount.get();
            int ltePending = ltePkgSendCount - ltePkgRecvCount.get();
            int d2dPending = d2dPkgSendCount - d2dPkgRecvCount.get();
            int d2d2Pending = d2d2PkgSendCount - d2d2PkgRecvCount.get();

            lastPath = currentPath;
            double wifiScore = MyClientSocket.isWifiReady
                    ? (double) wifiPending / WIFI_WEIGHT : Double.MAX_VALUE;
            double lteScore = MyClientSocket.isLteReady
                    ? (double) ltePending / LTE_WEIGHT : Double.MAX_VALUE;
            double d2dScore = d2dEnabled
                    ? (double) d2dPending / D2D_WEIGHT : Double.MAX_VALUE;
            double d2d2Score = d2d2Enabled
                    ? (double) d2d2Pending / D2D_WEIGHT : Double.MAX_VALUE;

            if (wifiScore <= lteScore && wifiScore <= d2dScore
                    && wifiScore <= d2d2Score) {
                currentPath = HonHdr.PATH_WIFI;
            } else if (lteScore <= d2dScore && lteScore <= d2d2Score) {
                currentPath = HonHdr.PATH_LTE;
            } else if (d2dScore <= d2d2Score) {
                currentPath = HonHdr.PATH_D2D_1;
            } else {
                currentPath = HonHdr.PATH_D2D_2;
            }

            if (lastPath != currentPath) {
                Log.i(TAG, "Legacy path switched: " + getPathName(lastPath) + " -> "
                        + getPathName(currentPath) + " (wifiPending=" + wifiPending
                        + ", ltePending=" + ltePending + ", d2dPending=" + d2dPending
                        + ", d2d2Pending=" + d2d2Pending
                        + ", groupId=" + groupIdCount + ")");
            }
        }
        return currentPath;
    }

    private void advanceGroup(int groupSize) {
        count++;
        if (count >= groupSize) {
            count = 0;
            groupIdCount++;
        }
    }

    public synchronized List<com.neu.entities.HonData> createMrttProbes(int connSeq) {
        List<com.neu.entities.HonData> result = new ArrayList<>();
        if (algorithm != Algorithm.MRTT || connSeq <= 0) return result;
        List<Byte> paths = new ArrayList<>();
        if (mode == Mode.AUTO && MyClientSocket.isWifiReady) paths.add(HonHdr.PATH_WIFI);
        if (mode == Mode.AUTO && MyClientSocket.isLteReady) paths.add(HonHdr.PATH_LTE);
        if (probeD2d) paths.add(HonHdr.PATH_D2D_1);
        if (mode != Mode.D2D_ONLY && probeD2d2) paths.add(HonHdr.PATH_D2D_2);
        for (byte path : paths) {
            int id = groupedScheduler.nextProbe(path);
            if (id > 0) result.add(new com.neu.entities.HonData(new HonHdr(
                    com.neu.entities.PacketAttribute.packetType.PROBEPKG, path, id,
                    HonHdr.MRTT_PROBE_MARKER, 0, connSeq, -1), new byte[0]));
        }
        return result;
    }

    public synchronized void probeSent(HonHdr hdr) {
        if (algorithm == Algorithm.MRTT && hdr.isMrttProbe()
                && hdr.getConnSeq() == Uplink.getInstance().getConnSeq())
            groupedScheduler.probeSent(hdr.getPathNum(), hdr.getProbeSeq());
    }

    public synchronized void probeReply(HonHdr hdr) {
        if (algorithm == Algorithm.MRTT && hdr.isMrttProbe()
                && hdr.getConnSeq() == Uplink.getInstance().getConnSeq()
                && groupedScheduler.probeReply(hdr.getPathNum(), hdr.getProbeSeq())) {
            handlePathResponse(hdr.getPathNum());
            Log.d(TAG, "mRTT probe RTT path=" + hdr.getPathNum() + " ms="
                    + groupedScheduler.rttMs(hdr.getPathNum()));
        }
    }

    private List<Byte> getEtaCandidates() {
        List<Byte> candidates = new ArrayList<>(4);
        if (mode == Mode.D2D_MULTI_ONLY) {
            if (d2dEnabled) candidates.add(HonHdr.PATH_D2D_1);
            if (d2d2Enabled) candidates.add(HonHdr.PATH_D2D_2);
            if (candidates.isEmpty()) candidates.add(HonHdr.PATH_D2D_1);
            return candidates;
        }
        if (MyClientSocket.isWifiReady) candidates.add(HonHdr.PATH_WIFI);
        if (MyClientSocket.isLteReady) candidates.add(HonHdr.PATH_LTE);
        if (d2dEnabled) candidates.add(HonHdr.PATH_D2D_1);
        if (d2d2Enabled) candidates.add(HonHdr.PATH_D2D_2);
        if (candidates.isEmpty()) candidates.add(HonHdr.PATH_D2D_1);
        return candidates;
    }



    private void logEtaSwitch() {
        if (lastPath == currentPath) {
            return;
        }
        EtaWindowPathScheduler.Snapshot value = etaScheduler.snapshot(currentPath);
        Log.i(TAG, "ETA path switched: " + getPathName(lastPath) + " -> "
                + getPathName(currentPath) + " (rateMbps="
                + String.format(Locale.US, "%.3f", value.rateBytesPerSecond * 8.0 / 1_000_000.0)
                + ", rttMs=" + String.format(Locale.US, "%.1f", value.rttMs)
                + ", queueBytes=" + value.queuedBytes
                + ", inflightBytes=" + value.inflightBytes
                + ", etaMs=" + String.format(Locale.US, "%.1f", value.lastEtaMs)
                + ", windowId=" + groupIdCount + ")");
    }

    private byte chooseD2dLane() {
        if (!d2dEnabled && !d2d2Enabled) {
            return HonHdr.PATH_D2D_1;
        }
        if (d2dEnabled && !d2d2Enabled) {
            return HonHdr.PATH_D2D_1;
        }
        if (!d2dEnabled && d2d2Enabled) {
            return HonHdr.PATH_D2D_2;
        }
        int d2dPending = d2dPkgSendCount - d2dPkgRecvCount.get();
        int d2d2Pending = d2d2PkgSendCount - d2d2PkgRecvCount.get();
        if (d2dPending - d2d2Pending > MAX_D2D_BACKLOG) {
            return HonHdr.PATH_D2D_2;
        }
        if (d2d2Pending - d2dPending > MAX_D2D_BACKLOG) {
            return HonHdr.PATH_D2D_1;
        }
        return (groupIdCount % 2 == 0) ? HonHdr.PATH_D2D_1 : HonHdr.PATH_D2D_2;
    }

    /**
     * Choose a healthy lane for Bitmap loss recovery without advancing the
     * normal group scheduler. Prefer a different lane so a packet does not
     * remain trapped behind the same congested path queue.
     */
    public synchronized byte getRecoveryPath(byte previousPath) {
        refreshD2dHealth();
        byte[] candidates;
        if (mode == Mode.D2D_ONLY) {
            candidates = new byte[]{HonHdr.PATH_D2D_1};
        } else if (mode == Mode.D2D_MULTI_ONLY) {
            candidates = new byte[]{HonHdr.PATH_D2D_1, HonHdr.PATH_D2D_2};
        } else {
            candidates = new byte[]{HonHdr.PATH_WIFI, HonHdr.PATH_LTE,
                    HonHdr.PATH_D2D_1, HonHdr.PATH_D2D_2};
        }

        byte best = previousPath;
        double bestScore = Double.MAX_VALUE;
        for (byte candidate : candidates) {
            if (candidate == previousPath || !isPathAvailable(candidate)) {
                continue;
            }
            double score = recoveryScore(candidate);
            if (score < bestScore) {
                bestScore = score;
                best = candidate;
            }
        }
        return best;
    }

    private double recoveryScore(byte pathNum) {
        switch (pathNum) {
            case HonHdr.PATH_WIFI:
                return (double) Math.max(0, wifiPkgSendCount - wifiPkgRecvCount.get()) / WIFI_WEIGHT;
            case HonHdr.PATH_LTE:
                return (double) Math.max(0, ltePkgSendCount - ltePkgRecvCount.get()) / LTE_WEIGHT;
            case HonHdr.PATH_D2D_1:
                return (double) Math.max(0, d2dPkgSendCount - d2dPkgRecvCount.get()) / D2D_WEIGHT;
            case HonHdr.PATH_D2D_2:
                return (double) Math.max(0, d2d2PkgSendCount - d2d2PkgRecvCount.get()) / D2D_WEIGHT;
            default:
                return Double.MAX_VALUE;
        }
    }

    public int getGroupId() {
        return groupIdCount;
    }

    public void incrementSendCount(byte pathNum) {
        switch (pathNum) {
            case HonHdr.PATH_WIFI:
                wifiPkgSendCount++;
                break;
            case HonHdr.PATH_LTE:
                ltePkgSendCount++;
                break;
            case HonHdr.PATH_D2D:
                d2dPkgSendCount++;
                break;
            case HonHdr.PATH_D2D_2:
                d2d2PkgSendCount++;
                break;
        }
    }

    public synchronized void recordPacketQueued(byte pathNum, int dataSeq, int packetBytes) {
        incrementSendCount(pathNum);
        if (algorithm == Algorithm.MRTT) groupedScheduler.onQueued(pathNum, dataSeq);
        if (algorithm == Algorithm.ETA_WINDOW) {
            etaScheduler.onPacketQueued(pathNum, dataSeq, packetBytes);

        }
    }

    public synchronized void recordPacketSent(byte pathNum, int dataSeq, int packetBytes) {
        if (algorithm == Algorithm.MRTT) groupedScheduler.onSent(pathNum, dataSeq);
        if (algorithm == Algorithm.ETA_WINDOW) {
            etaScheduler.onPacketSent(pathNum, dataSeq, packetBytes);

        }
    }

    public synchronized void recordPacketSendFailed(byte pathNum, int dataSeq, int packetBytes) {
        if (algorithm == Algorithm.MRTT) groupedScheduler.onFailed(pathNum, dataSeq);
        if (algorithm == Algorithm.ETA_WINDOW) {
            etaScheduler.onPacketSendFailed(pathNum, dataSeq, packetBytes);

        }
    }

    public void handleAck(byte pathNum) {
        handleAck(pathNum, -1);
    }

    public synchronized void handleAck(byte pathNum, int dataSeq) {
        switch (pathNum) {
            case HonHdr.PATH_WIFI:
                wifiPkgRecvCount.incrementAndGet();
                break;
            case HonHdr.PATH_LTE:
                ltePkgRecvCount.incrementAndGet();
                break;
            case HonHdr.PATH_D2D:
                d2dPkgRecvCount.incrementAndGet();
                d2dLastEndToEndAckAt = System.currentTimeMillis();
                d2dEnabled = true;
                break;
            case HonHdr.PATH_D2D_2:
                d2d2PkgRecvCount.incrementAndGet();
                d2d2LastEndToEndAckAt = System.currentTimeMillis();
                d2d2Enabled = true;
                break;
        }
        if (algorithm == Algorithm.MRTT && dataSeq > 0) {
            groupedScheduler.onAck(pathNum, dataSeq);
        }
        if (algorithm == Algorithm.ETA_WINDOW && dataSeq > 0) {
            etaScheduler.onEndToEndAck(pathNum, dataSeq);

        }
    }



    public String getSchedulingStatsSummary() {
        if (algorithm == Algorithm.ETA_WINDOW) {
            return getEtaStatsSummary();
        }
        if (algorithm == Algorithm.ROUND_ROBIN || algorithm == Algorithm.MRTT) {
            StringBuilder summary = new StringBuilder(algorithm == Algorithm.MRTT
                    ? "mRTT：固定32包分组" : "轮询：固定32包分组")
                    .append("，当前路径=").append(getCurrentPathName());
            if (algorithm == Algorithm.MRTT) {
                for (byte path : getEtaCandidates()) {
                    double rtt = groupedScheduler.rttMs(path);
                    summary.append("\n").append(getPathName(path)).append(": RTT=")
                            .append(Double.isNaN(rtt) ? "采样中"
                                    : String.format(Locale.US, "%.1fms", rtt));
                }
            }
            return summary.toString();
        }
        return "积压加权策略：固定32包分组，当前路径=" + getCurrentPathName()
                + "\nWiFi pending=" + (wifiPkgSendCount - wifiPkgRecvCount.get())
                + ", LTE pending=" + (ltePkgSendCount - ltePkgRecvCount.get())
                + "\n助力机1 pending=" + (d2dPkgSendCount - d2dPkgRecvCount.get())
                + ", 助力机2 pending=" + (d2d2PkgSendCount - d2d2PkgRecvCount.get());
    }

    public String getEtaStatsSummary() {
        StringBuilder result = new StringBuilder("ETA小窗口 N=")
                .append(EtaWindowPathScheduler.WINDOW_SIZE);
        for (byte path : new byte[]{HonHdr.PATH_WIFI, HonHdr.PATH_LTE,
                HonHdr.PATH_D2D_1, HonHdr.PATH_D2D_2}) {
            if (!isPathAvailable(path)) {
                continue;
            }
            EtaWindowPathScheduler.Snapshot value = etaScheduler.snapshot(path);
            result.append("\n").append(HonHdr.getPathName(path))
                    .append(": rate=")
                    .append(String.format(Locale.US, "%.3f",
                            value.rateBytesPerSecond * 8.0 / 1_000_000.0))
                    .append("Mbps, RTT=")
                    .append(String.format(Locale.US, "%.1f", value.rttMs))
                    .append("ms, queue=").append(value.queuedBytes)
                    .append("B, inflight=").append(value.inflightBytes)
                    .append("B, ETA=")
                    .append(String.format(Locale.US, "%.1f", value.lastEtaMs)).append("ms")
                    .append(", assigned=").append(value.assignmentCount)
                    .append(", acked=").append(value.ackCount);
        }
        return result.toString();
    }



    /**
     * Remove a permanently failed Bitmap V2 packet from legacy pending
     * accounting. This is deliberately not an ACK: a failed packet must not
     * make a path appear healthy.
     */
    public synchronized void handleTerminalFailure(byte pathNum) {
        switch (pathNum) {
            case HonHdr.PATH_WIFI:
                if (wifiPkgSendCount > 0) wifiPkgSendCount--;
                break;
            case HonHdr.PATH_LTE:
                if (ltePkgSendCount > 0) ltePkgSendCount--;
                break;
            case HonHdr.PATH_D2D_1:
                if (d2dPkgSendCount > 0) d2dPkgSendCount--;
                break;
            case HonHdr.PATH_D2D_2:
                if (d2d2PkgSendCount > 0) d2d2PkgSendCount--;
                break;
            default:
                break;
        }
    }

    public void handlePathResponse(byte pathNum) {
        if (pathNum == HonHdr.PATH_D2D_2) {
            d2d2LastEndToEndAckAt = System.currentTimeMillis();
            d2d2Enabled = true;
        } else if (pathNum == HonHdr.PATH_D2D_1) {
            d2dLastEndToEndAckAt = System.currentTimeMillis();
            d2dEnabled = true;
        }
    }

    private void refreshD2dHealth() {
        long now = System.currentTimeMillis();
        if (d2dEnabled && d2dPkgSendCount > d2dPkgRecvCount.get()
                && d2dLastEndToEndAckAt > 0
                && now - d2dLastEndToEndAckAt > D2D_ACK_STALE_MS) {
            d2dEnabled = false;
        }
        if (d2d2Enabled && d2d2PkgSendCount > d2d2PkgRecvCount.get()
                && d2d2LastEndToEndAckAt > 0
                && now - d2d2LastEndToEndAckAt > D2D_ACK_STALE_MS) {
            d2d2Enabled = false;
        }
    }

    private boolean isPathAvailable(byte pathNum) {
        if (pathNum == HonHdr.PATH_WIFI) {
            return MyClientSocket.isWifiReady;
        }
        if (pathNum == HonHdr.PATH_LTE) {
            return MyClientSocket.isLteReady;
        }
        if (pathNum == HonHdr.PATH_D2D_2) {
            return d2d2Enabled;
        }
        return pathNum != HonHdr.PATH_D2D_1 || d2dEnabled;
    }

    public static String getPathName(byte pathNum) {
        return HonHdr.getPathName(pathNum);
    }

    public String getCurrentPathName() {
        return getPathName(currentPath);
    }

    public void reset() {
        count = -1;
        groupIdCount = 0;
        currentPath = HonHdr.PATH_WIFI;
        lastPath = HonHdr.PATH_WIFI;
        mode = Mode.AUTO;
        algorithm = Algorithm.LEGACY;
        d2dEnabled = false;
        d2d2Enabled = false;
        probeD2d = probeD2d2 = false;
        wifiPkgSendCount = 0;
        ltePkgSendCount = 0;
        d2dPkgSendCount = 0;
        d2d2PkgSendCount = 0;
        wifiPkgRecvCount.set(0);
        ltePkgRecvCount.set(0);
        d2dPkgRecvCount.set(0);
        d2d2PkgRecvCount.set(0);
        d2dLastEndToEndAckAt = 0;
        d2d2LastEndToEndAckAt = 0;
        etaScheduler.reset();
        groupedScheduler.reset();
        Log.i(TAG, "Uplink scheduler reset");
    }
}
