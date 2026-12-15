package com.neu.acceleration.bitmap;

import java.net.InetSocketAddress;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/** Coalesces Bitmap ACKs: five new packets or ten milliseconds, whichever comes first. */
public final class BitmapAckBatcher {
    public static final int MAX_NEW_PACKETS = 5;
    public static final long MAX_DELAY_MS = 10L;

    public interface FlushListener {
        void flush(BitmapAckState state, AckTarget target, long echoReceiveNano, int echoSeq);
    }

    public static final class AckTarget {
        private final DatagramChannel channel;
        private final InetSocketAddress address;
        private final byte pathNum;
        private final int echoSeq;
        private final int connSeq;

        public AckTarget(DatagramChannel channel, InetSocketAddress address, byte pathNum,
                         int echoSeq, int connSeq) {
            this.channel = channel;
            this.address = address;
            this.pathNum = pathNum;
            this.echoSeq = echoSeq;
            this.connSeq = connSeq;
        }

        public DatagramChannel getChannel() { return channel; }
        public InetSocketAddress getAddress() { return address; }
        public byte getPathNum() { return pathNum; }
        public int getEchoSeq() { return echoSeq; }
        public int getConnSeq() { return connSeq; }
    }

    private static final ScheduledExecutorService TIMER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "proxy-bitmap-ack");
                thread.setDaemon(true);
                return thread;
            });

    private final FlushListener listener;
    private final BitmapAckState state;
    private int pendingNewPackets;
    private long lastReceiveNano;
    private AckTarget lastTarget;
    private int lastEchoSeq;
    private ScheduledFuture<?> scheduled;

    public BitmapAckBatcher(BitmapAckState state, FlushListener listener) {
        if (state == null) {
            throw new IllegalArgumentException("state is required");
        }
        if (listener == null) {
            throw new IllegalArgumentException("listener is required");
        }
        this.state = state;
        this.listener = listener;
    }

    public synchronized void onPacket(boolean isNew, boolean immediate, AckTarget target,
                                      long receiveNano) {
        lastTarget = target;
        lastEchoSeq = target == null ? 0 : target.getEchoSeq();
        lastReceiveNano = receiveNano;
        if (immediate) {
            cancelScheduled();
            pendingNewPackets = 0;
            listener.flush(state, target, receiveNano, lastEchoSeq);
            return;
        }
        if (isNew) {
            pendingNewPackets++;
        }
        if (pendingNewPackets >= MAX_NEW_PACKETS) {
            flushLocked();
        } else if (scheduled == null || scheduled.isDone()) {
            scheduled = TIMER.schedule(this::flush, MAX_DELAY_MS, TimeUnit.MILLISECONDS);
        }
    }

    private void flush() {
        synchronized (this) {
            flushLocked();
        }
    }

    private void flushLocked() {
        if (lastTarget == null || pendingNewPackets == 0) {
            cancelScheduled();
            return;
        }
        AckTarget target = lastTarget;
        long echoReceive = lastReceiveNano;
        pendingNewPackets = 0;
        lastReceiveNano = 0L;
        cancelScheduled();
        listener.flush(state, target, echoReceive, lastEchoSeq);
    }

    private void cancelScheduled() {
        if (scheduled != null) {
            scheduled.cancel(false);
            scheduled = null;
        }
    }

    public synchronized void reset() {
        pendingNewPackets = 0;
        lastReceiveNano = 0L;
        lastTarget = null;
        lastEchoSeq = 0;
        cancelScheduled();
    }
}
