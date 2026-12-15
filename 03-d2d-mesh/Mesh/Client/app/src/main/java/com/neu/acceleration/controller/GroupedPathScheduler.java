package com.neu.acceleration.controller;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/** Group-boundary round robin and minimum measured proxy RTT selection. */
public final class GroupedPathScheduler {
    private static final long TIMEOUT_NS = 10_000_000_000L;
    private static final double RTT_ALPHA = 0.125;
    interface NanoClock { long nanoTime(); }
    private final NanoClock clock;
    private final Map<Integer, Packet> packets = new HashMap<>();
    private final Map<Byte, Double> rtts = new HashMap<>();
    private final Map<Integer, Packet> probes = new HashMap<>();
    private final Map<Byte, Long> lastProbe = new HashMap<>();
    private int probeSequence;
    private byte lastRoundRobin;
    private byte lastWarmup;

    public GroupedPathScheduler() { this(System::nanoTime); }
    GroupedPathScheduler(NanoClock clock) { this.clock = clock; }

    public synchronized byte roundRobin(List<Byte> candidates) {
        byte selected = next(candidates, lastRoundRobin);
        lastRoundRobin = selected;
        return selected;
    }

    public synchronized byte minimumRtt(List<Byte> candidates) {
        requireCandidates(candidates);
        prune(clock.nanoTime());
        List<Byte> unknown = new ArrayList<>();
        for (byte path : candidates) {
            if (!rtts.containsKey(path)) unknown.add(path);
        }
        // Never compare an invented initial RTT with a real measurement.
        if (!unknown.isEmpty()) {
            lastWarmup = next(unknown, lastWarmup);
            return lastWarmup;
        }
        byte best = candidates.get(0);
        for (byte path : candidates) {
            if (rtts.get(path) < rtts.get(best)) best = path;
        }
        return best;
    }

    private static byte next(List<Byte> candidates, byte previous) {
        requireCandidates(candidates);
        // Callers supply the stable WiFi, LTE, D2D_1, D2D_2 order. Preserve
        // the cursor when the previous path disappears from the active set.
        for (byte path : candidates) if (path > previous) return path;
        return candidates.get(0);
    }

    private static void requireCandidates(List<Byte> candidates) {
        if (candidates == null || candidates.isEmpty()) {
            throw new IllegalArgumentException("At least one grouped path is required");
        }
    }

    public synchronized void onQueued(byte path, int seq) {
        long now = clock.nanoTime();
        prune(now);
        if (seq > 0) packets.put(seq, new Packet(path, now));
    }

    public synchronized void onSent(byte path, int seq) {
        Packet packet = packets.get(seq);
        if (packet != null && packet.path == path && !packet.sent) {
            packet.startNs = clock.nanoTime();
            packet.sent = true;
        }
    }

    public synchronized void onFailed(byte path, int seq) {
        Packet packet = packets.get(seq);
        if (packet != null && packet.path == path) packets.remove(seq);
    }

    public synchronized void onAck(byte path, int seq) {
        long now = clock.nanoTime();
        Packet packet = packets.get(seq);
        if (packet == null || packet.path != path) return;
        packets.remove(seq);
        long elapsed = now - packet.startNs;
        if (elapsed <= 0 || elapsed > TIMEOUT_NS) return;
        double sample = elapsed / 1_000_000.0;
        Double previous = rtts.get(path);
        rtts.put(path, previous == null ? sample
                : previous * (1.0 - RTT_ALPHA) + sample * RTT_ALPHA);
    }

    /** At most one pending probe per path, one attempt per second, three-second expiry. */
    public synchronized int nextProbe(byte path) {
        long now = clock.nanoTime();
        probes.values().removeIf(p -> now - p.startNs >= 3_000_000_000L);
        Long last = lastProbe.get(path);
        if (last != null && now - last < 1_000_000_000L) return 0;
        for (Packet p : probes.values()) if (p.path == path) return 0;
        lastProbe.put(path, now);
        if (++probeSequence <= 0) probeSequence = 1;
        probes.put(probeSequence, new Packet(path, now));
        return probeSequence;
    }

    public synchronized void probeSent(byte path, int id) {
        Packet p = probes.get(id);
        if (p != null && p.path == path && !p.sent) {
            p.startNs = clock.nanoTime();
            p.sent = true;
        }
    }

    public synchronized boolean probeReply(byte path, int id) {
        Packet p = probes.get(id);
        if (p == null || p.path != path || !p.sent) return false;
        probes.remove(id);
        long elapsed = clock.nanoTime() - p.startNs;
        if (elapsed <= 0 || elapsed >= 3_000_000_000L) return false;
        // Fresh probes replace stale estimates so recovered idle paths can compete promptly.
        rtts.put(path, elapsed / 1_000_000.0);
        return true;
    }

    public synchronized double rttMs(byte path) {
        Double value = rtts.get(path);
        return value == null ? Double.NaN : value;
    }

    private void prune(long now) {
        Iterator<Packet> iterator = packets.values().iterator();
        while (iterator.hasNext()) {
            if (now - iterator.next().startNs > TIMEOUT_NS) iterator.remove();
        }
    }

    public synchronized void reset() {
        packets.clear();
        probes.clear();
        lastProbe.clear();
        rtts.clear();
        lastRoundRobin = 0;
        lastWarmup = 0;
    }

    private static final class Packet {
        final byte path;
        long startNs;
        boolean sent;
        Packet(byte path, long startNs) { this.path = path; this.startNs = startNs; }
    }
}
