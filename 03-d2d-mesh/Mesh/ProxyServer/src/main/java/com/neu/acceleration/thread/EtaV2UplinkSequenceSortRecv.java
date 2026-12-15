package com.neu.acceleration.thread;

import com.neu.acceleration.eta.EtaV2SequenceReorderBuffer;
import com.neu.acceleration.eta.EtaV2DeliveryAckContext;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.node.ProxyServer;
import com.neu.utils.Util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Independent ETA V2 reorder/delivery component.
 *
 * <p>It intentionally does not share the legacy reorder buffer.  This keeps
 * the old and ETA V1 experiments at window=512 and wait=120 ms while V2 can
 * evolve independently.  A delivery callback is made only after the TUN
 * write reports the complete packet length.</p>
 */
public final class EtaV2UplinkSequenceSortRecv {
    public static final int REORDER_WINDOW = 2_048;
    public static final long REORDER_WAIT_MS = 300L;

    private static final ScheduledExecutorService REORDER_TIMER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "proxy-eta-v2-reorder");
                thread.setDaemon(true);
                return thread;
            });

    private final EtaV2SequenceReorderBuffer<PacketWithContext> reorderBuffer;
    private final TunWriter tunWriter;
    private ScheduledFuture<?> scheduled;

    public EtaV2UplinkSequenceSortRecv() {
        this(payload -> {
            int written = ProxyServer.getTun().write(Util.byte2Byffer(payload));
            if (written != payload.length) {
                throw new IOException("Short TUN write: " + written + "/" + payload.length);
            }
        });
    }

    /** Constructor used by tests and by embedders that own a TUN writer. */
    public EtaV2UplinkSequenceSortRecv(TunWriter tunWriter) {
        if (tunWriter == null) {
            throw new IllegalArgumentException("TUN writer is required");
        }
        this.tunWriter = tunWriter;
        this.reorderBuffer = new EtaV2SequenceReorderBuffer<>(REORDER_WINDOW, REORDER_WAIT_MS);
    }

    /**
     * Queues one ETA V2 packet.  The return value indicates that this sequence
     * was newly accepted by the V2 reorderer; duplicates/late packets return
     * false and never produce a second delivery event.
     */
    public synchronized boolean put(HonData honData, EtaV2DeliveryAckContext context,
                                    DeliveryListener listener) throws IOException {
        if (honData == null || honData.getHdr() == null || context == null) {
            throw new IllegalArgumentException("ETA V2 packet and ACK context are required");
        }
        long now = System.currentTimeMillis();
        EtaV2SequenceReorderBuffer.OfferResult<PacketWithContext> result =
                reorderBuffer.offer(honData.getHdr().getDataSeq(),
                        new PacketWithContext(honData, context), now);
        EtaV2SequenceReorderBuffer.Feedback feedback = reorderBuffer.snapshot(now);
        emit(result.getReady(), listener, feedback);
        scheduleGapFlush();
        return result.isAccepted();
    }

    private void scheduleGapFlush() {
        if (!reorderBuffer.hasGap() || (scheduled != null && !scheduled.isDone())) {
            return;
        }
        long delayMs = Math.max(1L,
                REORDER_WAIT_MS - reorderBuffer.oldestGapWaitMs(System.currentTimeMillis()));
        scheduled = REORDER_TIMER.schedule(() -> {
            synchronized (EtaV2UplinkSequenceSortRecv.this) {
                try {
                    long now = System.currentTimeMillis();
                    List<PacketWithContext> ready = reorderBuffer.flushExpired(now);
                    emit(ready, pendingListener, reorderBuffer.snapshot(now));
                } catch (IOException e) {
                    // A failed TUN write never reaches pendingListener.  Keep
                    // the timer alive for later packets and report the error.
                    e.printStackTrace();
                } finally {
                    scheduled = null;
                    scheduleGapFlush();
                }
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    /* The delayed timer needs the listener associated with this link. */
    private DeliveryListener pendingListener;

    private void emit(List<PacketWithContext> ready, DeliveryListener listener,
                      EtaV2SequenceReorderBuffer.Feedback feedback) throws IOException {
        if (listener != null) {
            pendingListener = listener;
        }
        DeliveryListener effective = listener != null ? listener : pendingListener;
        for (PacketWithContext packet : ready) {
            emitOne(packet, effective, feedback);
        }
    }

    private void emitOne(PacketWithContext packet, DeliveryListener listener,
                         EtaV2SequenceReorderBuffer.Feedback feedback) throws IOException {
        byte[] payload = packet.honData.getData();
        if (payload == null || payload.length == 0) {
            throw new IOException("Empty ETA V2 TUN payload");
        }
        // Callback is deliberately after the write.  If write throws or is
        // short, no delivery ACK is generated.
        tunWriter.write(payload);
        if (listener != null) {
            listener.onDelivered(new DeliveryEvent(packet.honData.getHdr().getDataSeq(),
                    packet.context, new Feedback(feedback.nextExpectedSeq,
                    feedback.reorderQueueLength, clampToInt(feedback.oldestGapWaitMs))));
        }
    }

    private static int clampToInt(long value) {
        return (int) Math.min(Integer.MAX_VALUE, Math.max(0L, value));
    }

    public synchronized void reset() {
        reorderBuffer.reset();
        if (scheduled != null) {
            scheduled.cancel(false);
            scheduled = null;
        }
        pendingListener = null;
    }

    public synchronized Feedback snapshot() {
        EtaV2SequenceReorderBuffer.Feedback value =
                reorderBuffer.snapshot(System.currentTimeMillis());
        return new Feedback(value.nextExpectedSeq, value.reorderQueueLength,
                clampToInt(value.oldestGapWaitMs));
    }

    public interface TunWriter {
        void write(byte[] payload) throws IOException;
    }

    public interface DeliveryListener {
        void onDelivered(DeliveryEvent event) throws IOException;
    }

    public static final class DeliveryEvent {
        private final int dataSeq;
        private final EtaV2DeliveryAckContext context;
        private final Feedback feedback;

        private DeliveryEvent(int dataSeq, EtaV2DeliveryAckContext context, Feedback feedback) {
            this.dataSeq = dataSeq;
            this.context = context;
            this.feedback = feedback;
        }

        public int getDataSeq() {
            return dataSeq;
        }

        public EtaV2DeliveryAckContext getContext() {
            return context;
        }

        public Feedback getFeedback() {
            return feedback;
        }
    }

    public static final class Feedback {
        public final int nextExpectedSeq;
        public final int reorderQueueLength;
        public final int oldestGapWaitMs;

        private Feedback(int nextExpectedSeq, int reorderQueueLength, int oldestGapWaitMs) {
            this.nextExpectedSeq = nextExpectedSeq;
            this.reorderQueueLength = reorderQueueLength;
            this.oldestGapWaitMs = oldestGapWaitMs;
        }
    }

    private static final class PacketWithContext {
        private final HonData honData;
        private final EtaV2DeliveryAckContext context;

        private PacketWithContext(HonData honData, EtaV2DeliveryAckContext context) {
            this.honData = honData;
            this.context = context;
        }
    }
}
