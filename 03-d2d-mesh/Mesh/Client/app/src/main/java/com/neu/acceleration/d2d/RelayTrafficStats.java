package com.neu.acceleration.d2d;

import com.neu.entities.HonData;
import com.neu.entities.PacketAttribute;

import java.util.Collections;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.LongSupplier;

public final class RelayTrafficStats implements RelayTrafficRecorder {
    private static final int HON_HEADER_BYTES = 30;
    public enum Leg {
        D2D_UPLINK_RECEIVED,
        LTE_UPLINK_SENT,
        LTE_DOWNLINK_RECEIVED,
        D2D_DOWNLINK_SENT
    }

    private static final RelayTrafficStats SHARED = new RelayTrafficStats();

    private final LongSupplier clock;
    private final EnumMap<Leg, MutableCounter> totals = new EnumMap<>(Leg.class);
    private final Map<Integer, EnumMap<Leg, MutableCounter>> sessions = new LinkedHashMap<>();
    private long lastBusinessPacketAt = -1L;

    public RelayTrafficStats() {
        this(System::currentTimeMillis);
    }

    RelayTrafficStats(LongSupplier clock) {
        if (clock == null) {
            throw new IllegalArgumentException("clock is required");
        }
        this.clock = clock;
        initializeCounters(totals);
    }

    public static RelayTrafficStats shared() {
        return SHARED;
    }

    public static int wireBytes(HonData packet) {
        if (packet == null || packet.getHdr() == null) {
            return 0;
        }
        return HON_HEADER_BYTES + (packet.getData() == null ? 0 : packet.getData().length);
    }

    @Override
    public synchronized void record(Leg leg, HonData packet, int wireBytes, boolean accepted) {
        if (!accepted || leg == null || packet == null || packet.getHdr() == null
                || packet.getHdr().getType() != PacketAttribute.packetType.DATAPKG
                || wireBytes < 0) {
            return;
        }

        totals.get(leg).add(wireBytes);
        int connSeq = packet.getHdr().getConnSeq();
        EnumMap<Leg, MutableCounter> sessionCounters = sessions.get(connSeq);
        if (sessionCounters == null) {
            sessionCounters = new EnumMap<>(Leg.class);
            initializeCounters(sessionCounters);
            sessions.put(connSeq, sessionCounters);
        }
        sessionCounters.get(leg).add(wireBytes);
        lastBusinessPacketAt = clock.getAsLong();
    }

    public synchronized Snapshot snapshot() {
        EnumMap<Leg, CounterSnapshot> totalCopy = snapshotCounters(totals);
        Map<Integer, SessionSnapshot> sessionCopy = new LinkedHashMap<>();
        for (Map.Entry<Integer, EnumMap<Leg, MutableCounter>> entry : sessions.entrySet()) {
            sessionCopy.put(entry.getKey(), new SessionSnapshot(snapshotCounters(entry.getValue())));
        }
        return new Snapshot(clock.getAsLong(), lastBusinessPacketAt, totalCopy, sessionCopy);
    }

    public synchronized void reset() {
        totals.clear();
        initializeCounters(totals);
        sessions.clear();
        lastBusinessPacketAt = -1L;
    }

    private static void initializeCounters(EnumMap<Leg, MutableCounter> counters) {
        for (Leg leg : Leg.values()) {
            counters.put(leg, new MutableCounter());
        }
    }

    private static EnumMap<Leg, CounterSnapshot> snapshotCounters(
            EnumMap<Leg, MutableCounter> source) {
        EnumMap<Leg, CounterSnapshot> result = new EnumMap<>(Leg.class);
        for (Leg leg : Leg.values()) {
            MutableCounter counter = source.get(leg);
            result.put(leg, new CounterSnapshot(counter.packets, counter.bytes));
        }
        return result;
    }

    private static final class MutableCounter {
        private long packets;
        private long bytes;

        private void add(int wireBytes) {
            packets++;
            bytes += wireBytes;
        }
    }

    public static final class CounterSnapshot {
        private final long packets;
        private final long bytes;

        private CounterSnapshot(long packets, long bytes) {
            this.packets = packets;
            this.bytes = bytes;
        }

        public long getPackets() {
            return packets;
        }

        public long getBytes() {
            return bytes;
        }
    }

    public static final class SessionSnapshot {
        private final Map<Leg, CounterSnapshot> counters;

        private SessionSnapshot(EnumMap<Leg, CounterSnapshot> counters) {
            this.counters = Collections.unmodifiableMap(counters);
        }

        public CounterSnapshot get(Leg leg) {
            return counters.get(leg);
        }
    }

    public static final class Snapshot {
        private final long capturedAt;
        private final long lastBusinessPacketAt;
        private final Map<Leg, CounterSnapshot> totals;
        private final Map<Integer, SessionSnapshot> sessions;

        private Snapshot(long capturedAt, long lastBusinessPacketAt,
                         EnumMap<Leg, CounterSnapshot> totals,
                         Map<Integer, SessionSnapshot> sessions) {
            this.capturedAt = capturedAt;
            this.lastBusinessPacketAt = lastBusinessPacketAt;
            this.totals = Collections.unmodifiableMap(totals);
            this.sessions = Collections.unmodifiableMap(sessions);
        }

        public CounterSnapshot get(Leg leg) {
            return totals.get(leg);
        }

        public SessionSnapshot getSession(int connSeq) {
            return sessions.get(connSeq);
        }

        public Map<Integer, SessionSnapshot> getSessions() {
            return sessions;
        }

        public boolean isActive(long timeoutMs) {
            return timeoutMs >= 0 && lastBusinessPacketAt >= 0
                    && capturedAt - lastBusinessPacketAt <= timeoutMs;
        }

        public double bytesPerSecondSince(Snapshot previous, Leg leg) {
            if (previous == null || leg == null) {
                return 0.0;
            }
            long elapsedMs = capturedAt - previous.capturedAt;
            if (elapsedMs <= 0) {
                return 0.0;
            }
            long byteDelta = get(leg).bytes - previous.get(leg).bytes;
            return Math.max(0L, byteDelta) * 1000.0 / elapsedMs;
        }
    }
}
