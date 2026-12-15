package com.neu.acceleration.controller;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 上行 ACK、RTT 估计和单次超时重传管理。
 */
public class UplinkReliabilityManager {
    private static final long INITIAL_RTO_NS = TimeUnit.MILLISECONDS.toNanos(80);
    private static final long MIN_RTO_NS = TimeUnit.MILLISECONDS.toNanos(40);
    private static final long MAX_RTO_NS = TimeUnit.MILLISECONDS.toNanos(500);
    private static final long CHECK_INTERVAL_MS = 5;
    private static final int MAX_RETRANSMISSION_ATTEMPTS = 0;

    public interface RetransmissionHandler {
        byte selectRetransmissionPath(byte previousPath);

        boolean enqueueRetransmission(int seq, byte[] data, byte pathNum);

        void transmissionTimedOut(byte pathNum);
    }

    private final ConcurrentHashMap<Integer, PendingPacket> pendingPackets =
            new ConcurrentHashMap<>();
    private final RttEstimator wifiRtt = new RttEstimator();
    private final RttEstimator lteRtt = new RttEstimator();
    private final RetransmissionHandler handler;
    private final ScheduledExecutorService scheduler;

    public UplinkReliabilityManager(RetransmissionHandler handler) {
        this.handler = handler;
        this.scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "uplink-retransmission");
            thread.setDaemon(true);
            return thread;
        });
        scheduler.scheduleAtFixedRate(
                this::checkTimeouts,
                CHECK_INTERVAL_MS,
                CHECK_INTERVAL_MS,
                TimeUnit.MILLISECONDS
        );
    }

    /**
     * 在 DatagramChannel.send 前登记发送。返回 false 表示该重传已经被 ACK 取消。
     */
    public boolean prepareSend(HonData honData, byte pathNum) {
        PacketAttribute.packetType type = honData.getHdr().getType();
        int seq = honData.getHdr().getDataSeq();
        long timestamp = honData.getHdr().getTimeStamp();

        if (type == PacketAttribute.packetType.DATAPKG || type == PacketAttribute.packetType.NAKPKG) {
            pendingPackets.putIfAbsent(
                    seq,
                    new PendingPacket(seq, honData.getData(), pathNum, timestamp)
            );
            return true;
        }

        if (type != PacketAttribute.packetType.RETRANS) {
            return true;
        }

        PendingPacket pending = pendingPackets.get(seq);
        if (pending == null) {
            return false;
        }
        synchronized (pending) {
            if (!pending.retransmissionQueued) {
                return false;
            }
            return true;
        }
    }

    public void sendSucceeded(HonData honData, byte pathNum) {
        if (honData.getHdr().getType() != PacketAttribute.packetType.RETRANS) {
            return;
        }

        PendingPacket pending = pendingPackets.get(honData.getHdr().getDataSeq());
        if (pending == null) {
            return;
        }
        synchronized (pending) {
            pending.lastPath = pathNum;
            pending.lastSendTimestamp = honData.getHdr().getTimeStamp();
            pending.retransmissionQueued = false;
        }
    }

    public void sendFailed(HonData honData) {
        PacketAttribute.packetType type = honData.getHdr().getType();
        int seq = honData.getHdr().getDataSeq();
        PendingPacket pending = pendingPackets.get(seq);
        if (pending == null) {
            return;
        }

        if (type == PacketAttribute.packetType.DATAPKG || type == PacketAttribute.packetType.NAKPKG) {
            if (pending.lastSendTimestamp == honData.getHdr().getTimeStamp()) {
                pendingPackets.remove(seq, pending);
            }
            return;
        }

        if (type == PacketAttribute.packetType.RETRANS) {
            synchronized (pending) {
                pending.retransmissionQueued = false;
                pending.lastSendTimestamp = System.nanoTime();
            }
        }
    }

    public boolean acknowledge(byte pathNum, int seq, long echoedTimestamp) {
        PendingPacket pending = pendingPackets.get(seq);
        if (pending == null) {
            return false;
        }
        synchronized (pending) {
            if (pending.lastPath != pathNum || echoedTimestamp != pending.lastSendTimestamp
                    || !pendingPackets.remove(seq, pending)) {
                return false;
            }
            long sample = System.nanoTime() - echoedTimestamp;
            if (pending.retransmissionAttempts == 0 && sample > 0) {
                estimator(pathNum).update(sample);
            }
            return true;
        }
    }

    public long getRtoMillis(byte pathNum) {
        return TimeUnit.NANOSECONDS.toMillis(estimator(pathNum).getRto());
    }

    public synchronized void clear() {
        pendingPackets.clear();
        wifiRtt.reset();
        lteRtt.reset();
    }

    void shutdownNow() {
        scheduler.shutdownNow();
    }

    private synchronized void checkTimeouts() {
        long now = System.nanoTime();
        for (PendingPacket pending : pendingPackets.values()) {
            byte retransmissionPath = 0;
            boolean remove = false;

            synchronized (pending) {
                long rto = estimator(pending.lastPath).getRto();
                long elapsed = now - pending.lastSendTimestamp;

                if (pending.retransmissionAttempts >= MAX_RETRANSMISSION_ATTEMPTS) {
                    long retention = Math.max(rto * 2, TimeUnit.MILLISECONDS.toNanos(500));
                    remove = elapsed >= retention;
                } else if (!pending.retransmissionQueued && elapsed >= rto) {
                    retransmissionPath = handler.selectRetransmissionPath(pending.lastPath);
                    if (retransmissionPath != 0) {
                        pending.retransmissionQueued = true;
                        pending.retransmissionAttempts++;
                    }
                }
            }

            if (remove) {
                // Expiry releases the reservation even when retransmission is disabled.
                if (pendingPackets.remove(pending.seq, pending)) {
                    handler.transmissionTimedOut(pending.lastPath);
                }
                continue;
            }
            if (retransmissionPath == 0) {
                continue;
            }

            handler.transmissionTimedOut(pending.lastPath);
            if (!handler.enqueueRetransmission(
                    pending.seq,
                    pending.data,
                    retransmissionPath
            )) {
                synchronized (pending) {
                    pending.retransmissionQueued = false;
                    pending.lastSendTimestamp = now;
                }
            }
        }
    }

    private RttEstimator estimator(byte pathNum) {
        return pathNum == HonHdr.PATH_WIFI ? wifiRtt : lteRtt;
    }

    private static class PendingPacket {
        final int seq;
        final byte[] data;
        byte lastPath;
        long lastSendTimestamp;
        int retransmissionAttempts;
        boolean retransmissionQueued;

        PendingPacket(int seq, byte[] data, byte pathNum, long timestamp) {
            this.seq = seq;
            this.data = data;
            this.lastPath = pathNum;
            this.lastSendTimestamp = timestamp;
        }
    }

    private static class RttEstimator {
        private long srtt = -1;
        private long rttVar;

        synchronized void update(long sample) {
            if (srtt < 0) {
                srtt = sample;
                rttVar = sample / 2;
            } else {
                long deviation = Math.abs(srtt - sample);
                rttVar = (3 * rttVar + deviation) / 4;
                srtt = (7 * srtt + sample) / 8;
            }
        }

        synchronized long getRto() {
            if (srtt < 0) {
                return INITIAL_RTO_NS;
            }
            long rto = srtt + 4 * rttVar;
            return Math.max(MIN_RTO_NS, Math.min(MAX_RTO_NS, rto));
        }

        synchronized void reset() {
            srtt = -1;
            rttVar = 0;
        }
    }
}
