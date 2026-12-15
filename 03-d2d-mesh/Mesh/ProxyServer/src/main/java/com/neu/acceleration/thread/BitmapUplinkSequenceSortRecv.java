package com.neu.acceleration.thread;

import com.neu.acceleration.bitmap.BitmapSequenceReorderBuffer;
import com.neu.entities.node.ProxyServer;
import com.neu.utils.Util;

import java.io.IOException;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Bitmap V2 delivery reorderer.
 *
 * ACK state records arrival independently, while this component restores the
 * VPN read order before packets reach TUN. A missing packet is held only for
 * a bounded interval, so a permanently lost outer packet cannot block the
 * inner transport forever. Packets arriving after a skipped gap are ignored
 * instead of being injected very late.
 */
public final class BitmapUplinkSequenceSortRecv {
    public static final int REORDER_WINDOW = 2_048;
    public static final long REORDER_WAIT_MS = 120L;

    private static final ScheduledExecutorService REORDER_TIMER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "proxy-bitmap-reorder");
                thread.setDaemon(true);
                return thread;
            });

    private final BitmapSequenceReorderBuffer<Delivery> reorderBuffer =
            new BitmapSequenceReorderBuffer<>(REORDER_WINDOW, REORDER_WAIT_MS);
    private ScheduledFuture<?> scheduled;

    /** Queue a valid packet. Passing null marks a consumed tombstone sequence. */
    public synchronized void put(int sequence, byte[] payload) throws IOException {
        emit(reorderBuffer.offer(sequence, new Delivery(payload), System.currentTimeMillis()));
        scheduleGapFlush();
    }

    private void scheduleGapFlush() {
        if (!reorderBuffer.hasGap() || (scheduled != null && !scheduled.isDone())) {
            return;
        }
        long delayMs = Math.max(1L,
                reorderBuffer.remainingWaitMs(System.currentTimeMillis()));
        scheduled = REORDER_TIMER.schedule(() -> {
            synchronized (BitmapUplinkSequenceSortRecv.this) {
                try {
                    emit(reorderBuffer.flushExpired(System.currentTimeMillis()));
                } catch (IOException e) {
                    e.printStackTrace();
                } finally {
                    scheduled = null;
                    scheduleGapFlush();
                }
            }
        }, delayMs, TimeUnit.MILLISECONDS);
    }

    private void emit(List<Delivery> ready) throws IOException {
        for (Delivery delivery : ready) {
            if (delivery.payload != null) {
                ProxyServer.getTun().write(Util.byte2Byffer(delivery.payload));
            }
        }
    }

    public synchronized void reset() {
        reorderBuffer.reset();
        if (scheduled != null) {
            scheduled.cancel(false);
            scheduled = null;
        }
    }

    private static final class Delivery {
        private final byte[] payload;

        private Delivery(byte[] payload) {
            this.payload = payload;
        }
    }
}
