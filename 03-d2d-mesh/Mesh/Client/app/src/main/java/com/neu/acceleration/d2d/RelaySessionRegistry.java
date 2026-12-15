package com.neu.acceleration.d2d;

import com.neu.entities.HonData;
import com.neu.entities.PacketAttribute;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.LinkedBlockingDeque;

public class RelaySessionRegistry {
    public static final int DEFAULT_QUEUE_CAPACITY = 512;
    private static final RelaySessionRegistry SHARED = new RelaySessionRegistry(null, 2,
            DEFAULT_QUEUE_CAPACITY);

    private final Map<Integer, RelaySession> sessions = new LinkedHashMap<>();
    private UUID expectedSessionId;
    private int maxClients;
    private int queueCapacity;
    private int uplinkCursor;
    private int downlinkCursor;

    public RelaySessionRegistry(UUID expectedSessionId, int maxClients) {
        this(expectedSessionId, maxClients, DEFAULT_QUEUE_CAPACITY);
    }

    RelaySessionRegistry(UUID expectedSessionId, int maxClients, int queueCapacity) {
        validateLimits(maxClients, queueCapacity);
        this.expectedSessionId = expectedSessionId;
        this.maxClients = maxClients;
        this.queueCapacity = queueCapacity;
    }

    public static RelaySessionRegistry shared() {
        return SHARED;
    }

    public synchronized void configure(UUID sessionId, int maxClients) {
        if (sessionId == null) {
            throw new IllegalArgumentException("sessionId is required");
        }
        validateLimits(maxClients, DEFAULT_QUEUE_CAPACITY);
        resetLocked();
        expectedSessionId = sessionId;
        this.maxClients = maxClients;
        queueCapacity = DEFAULT_QUEUE_CAPACITY;
    }

    public synchronized PeerHelloCodec.Status register(int connSeq, PeerHelloCodec.Request request) {
        if (connSeq <= 0 || request == null) {
            return PeerHelloCodec.Status.IDENTITY_CONFLICT;
        }
        if (expectedSessionId == null) {
            expectedSessionId = request.getSessionId();
        }
        if (!expectedSessionId.equals(request.getSessionId())) {
            return PeerHelloCodec.Status.SESSION_MISMATCH;
        }

        RelaySession existing = sessions.get(connSeq);
        if (existing != null) {
            if (!existing.androidId.equals(request.getAndroidId())) {
                return PeerHelloCodec.Status.IDENTITY_CONFLICT;
            }
            existing.virtualAddress = request.getVirtualAddress();
            existing.touch();
            return PeerHelloCodec.Status.ACCEPTED;
        }
        for (RelaySession session : sessions.values()) {
            if (session.androidId.equals(request.getAndroidId())) {
                return PeerHelloCodec.Status.IDENTITY_CONFLICT;
            }
        }
        if (sessions.size() >= maxClients) {
            return PeerHelloCodec.Status.FULL;
        }

        sessions.put(connSeq, new RelaySession(connSeq, request.getAndroidId(),
                request.getVirtualAddress(), queueCapacity));
        notifyAll();
        return PeerHelloCodec.Status.ACCEPTED;
    }

    public boolean offerUplink(HonData packet) {
        return offer(packet, true);
    }

    public boolean offerDownlink(HonData packet) {
        return offer(packet, false);
    }

    private boolean offer(HonData packet, boolean uplink) {
        if (packet == null || packet.getHdr() == null) {
            return false;
        }
        RelaySession session;
        synchronized (this) {
            session = sessions.get(packet.getHdr().getConnSeq());
        }
        if (session == null) {
            return false;
        }
        LinkedBlockingDeque<HonData> queue = uplink ? session.uplinkQueue : session.downlinkQueue;
        boolean accepted = enqueue(queue, packet);
        if (accepted) {
            synchronized (this) {
                session.touch();
                notifyAll();
            }
        }
        return accepted;
    }

    private boolean enqueue(LinkedBlockingDeque<HonData> queue, HonData packet) {
        boolean control = packet.getHdr().getType() != PacketAttribute.packetType.DATAPKG;
        if (control) {
            if (queue.offerFirst(packet)) {
                return true;
            }
            synchronized (queue) {
                Iterator<HonData> iterator = queue.descendingIterator();
                while (iterator.hasNext()) {
                    HonData queued = iterator.next();
                    if (queued.getHdr().getType() == PacketAttribute.packetType.DATAPKG) {
                        iterator.remove();
                        return queue.offerFirst(packet);
                    }
                }
            }
            return false;
        }
        return queue.offerLast(packet);
    }

    public synchronized List<RoutedPacket> drainUplinkFair(int quantum, int maxPackets) {
        DrainResult result = drainFair(true, quantum, maxPackets, uplinkCursor);
        uplinkCursor = result.nextCursor;
        return result.packets;
    }

    public synchronized List<RoutedPacket> drainDownlinkFair(int quantum, int maxPackets) {
        DrainResult result = drainFair(false, quantum, maxPackets, downlinkCursor);
        downlinkCursor = result.nextCursor;
        return result.packets;
    }

    private DrainResult drainFair(boolean uplink, int quantum, int maxPackets, int cursor) {
        if (quantum <= 0 || maxPackets <= 0 || sessions.isEmpty()) {
            return new DrainResult(new ArrayList<>(), 0);
        }
        List<RelaySession> snapshot = new ArrayList<>(sessions.values());
        int start = cursor % snapshot.size();
        List<RoutedPacket> output = new ArrayList<>(Math.min(maxPackets, quantum * snapshot.size()));
        for (int offset = 0; offset < snapshot.size() && output.size() < maxPackets; offset++) {
            RelaySession session = snapshot.get((start + offset) % snapshot.size());
            LinkedBlockingDeque<HonData> queue = uplink ? session.uplinkQueue : session.downlinkQueue;
            for (int count = 0; count < quantum && output.size() < maxPackets; count++) {
                HonData packet = queue.pollFirst();
                if (packet == null) {
                    break;
                }
                output.add(new RoutedPacket(session, packet));
            }
        }
        return new DrainResult(output, (start + 1) % snapshot.size());
    }

    public synchronized void requeueDownlink(List<RoutedPacket> packets) {
        for (int i = packets.size() - 1; i >= 0; i--) {
            RoutedPacket routed = packets.get(i);
            RelaySession current = sessions.get(routed.session.connSeq);
            if (current != null) {
                current.downlinkQueue.offerFirst(routed.packet);
            }
        }
        notifyAll();
    }

    public synchronized void awaitUplinkData(long timeoutMs) throws InterruptedException {
        if (!hasData(true)) {
            wait(timeoutMs);
        }
    }

    public synchronized void awaitDownlinkData(long timeoutMs) throws InterruptedException {
        if (!hasData(false)) {
            wait(timeoutMs);
        }
    }

    private boolean hasData(boolean uplink) {
        for (RelaySession session : sessions.values()) {
            if (!(uplink ? session.uplinkQueue : session.downlinkQueue).isEmpty()) {
                return true;
            }
        }
        return false;
    }

    public synchronized int removeStale(long staleMs) {
        long threshold = System.currentTimeMillis() - staleMs;
        int removed = 0;
        Iterator<RelaySession> iterator = sessions.values().iterator();
        while (iterator.hasNext()) {
            if (iterator.next().lastSeenAt < threshold) {
                iterator.remove();
                removed++;
            }
        }
        return removed;
    }

    public synchronized RelaySession getSession(int connSeq) {
        return sessions.get(connSeq);
    }

    public synchronized List<RelaySession> getSessionsSnapshot() {
        return new ArrayList<>(sessions.values());
    }

    public synchronized int size() {
        return sessions.size();
    }

    public synchronized void reset() {
        resetLocked();
        expectedSessionId = null;
    }

    private void resetLocked() {
        sessions.clear();
        uplinkCursor = 0;
        downlinkCursor = 0;
    }

    private static void validateLimits(int maxClients, int queueCapacity) {
        if (maxClients <= 0 || queueCapacity <= 0) {
            throw new IllegalArgumentException("Relay limits must be positive");
        }
    }

    public static final class RelaySession {
        private final int connSeq;
        private final String androidId;
        private volatile int virtualAddress;
        private volatile long lastSeenAt;
        private final LinkedBlockingDeque<HonData> uplinkQueue;
        private final LinkedBlockingDeque<HonData> downlinkQueue;

        private RelaySession(int connSeq, String androidId, int virtualAddress, int queueCapacity) {
            this.connSeq = connSeq;
            this.androidId = androidId;
            this.virtualAddress = virtualAddress;
            this.uplinkQueue = new LinkedBlockingDeque<>(queueCapacity);
            this.downlinkQueue = new LinkedBlockingDeque<>(queueCapacity);
            touch();
        }

        private void touch() {
            lastSeenAt = System.currentTimeMillis();
        }

        public int getConnSeq() {
            return connSeq;
        }

        public String getAndroidId() {
            return androidId;
        }

        public int getVirtualAddress() {
            return virtualAddress;
        }

        public long getLastSeenAt() {
            return lastSeenAt;
        }

        public LinkedBlockingDeque<HonData> getUplinkQueue() {
            return uplinkQueue;
        }

        public LinkedBlockingDeque<HonData> getDownlinkQueue() {
            return downlinkQueue;
        }
    }

    public static final class RoutedPacket {
        private final RelaySession session;
        private final HonData packet;

        private RoutedPacket(RelaySession session, HonData packet) {
            this.session = session;
            this.packet = packet;
        }

        public RelaySession getSession() {
            return session;
        }

        public HonData getPacket() {
            return packet;
        }
    }

    private static final class DrainResult {
        private final List<RoutedPacket> packets;
        private final int nextCursor;

        private DrainResult(List<RoutedPacket> packets, int nextCursor) {
            this.packets = packets;
            this.nextCursor = nextCursor;
        }
    }
}
