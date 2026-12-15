package com.neu.acceleration.thread;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.node.ProxyServer;
import com.neu.utils.Util;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

public class UplinkSequenceSortRecv {
    private static final int REORDER_WINDOW = 512;
    private static final long REORDER_WAIT_MS = 120;
    private static final ScheduledExecutorService REORDER_TIMER =
            Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, "proxy-uplink-reorder");
                thread.setDaemon(true);
                return thread;
            });

    private final SequenceReorderBuffer<PacketWithPath> reorderBuffer =
            new SequenceReorderBuffer<>(REORDER_WINDOW, REORDER_WAIT_MS);
    private final AtomicBoolean flushScheduled = new AtomicBoolean(false);

    public synchronized void put(HonData honData, String pathName) throws IOException {
        if (honData.getHdr().getGroupId() < 0) {
            writeToTun(honData);
            return;
        }
        emit(reorderBuffer.offer(honData.getHdr().getDataSeq(),
                new PacketWithPath(honData, pathName), System.currentTimeMillis()));
        scheduleGapFlush();
    }

    private void scheduleGapFlush() {
        if (!reorderBuffer.hasGap() || !flushScheduled.compareAndSet(false, true)) {
            return;
        }
        REORDER_TIMER.schedule(() -> {
            synchronized (UplinkSequenceSortRecv.this) {
                try {
                    emit(reorderBuffer.flushExpired(System.currentTimeMillis()));
                } catch (IOException e) {
                    e.printStackTrace();
                } finally {
                    flushScheduled.set(false);
                    scheduleGapFlush();
                }
            }
        }, REORDER_WAIT_MS, TimeUnit.MILLISECONDS);
    }

    private void emit(List<PacketWithPath> ready) throws IOException {
        for (PacketWithPath packet : ready) {
            writeToTun(packet.honData);
        }
    }

    private void writeToTun(HonData honData) throws IOException {
        ByteBuffer buffer = Util.byte2Byffer(honData.getData());
        ProxyServer.getTun().write(buffer);
    }

    public synchronized void reset() {
        reorderBuffer.reset();
        flushScheduled.set(false);
    }

    public static String getPathName(byte pathNum) {
        return HonHdr.getPathName(pathNum);
    }

    private static final class PacketWithPath {
        private final HonData honData;
        @SuppressWarnings("unused")
        private final String pathName;

        private PacketWithPath(HonData honData, String pathName) {
            this.honData = honData;
            this.pathName = pathName;
        }
    }
}
