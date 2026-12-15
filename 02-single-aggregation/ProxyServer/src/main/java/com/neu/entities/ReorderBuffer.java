package com.neu.entities;

import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Consumer;

/**
 * 上行数据包重排缓冲区。
 *
 * 首包立即交付；后续乱序包短暂缓存。缺包超过时间预算后跳过缺口，
 * 避免游戏流量因等待单个丢包而持续阻塞。
 */
public class ReorderBuffer {
    private static final int MAX_BUFFER_SIZE = 256;
    private static final long FLUSH_TIMEOUT_MS = 20;
    private static final long MAX_TOTAL_QUEUE_MS = 20;
    private static final long FLUSH_CHECK_INTERVAL_MS = 5;

    private final TreeMap<Integer, byte[]> buffer = new TreeMap<>();
    private final TreeMap<Integer, Long> bufferQueuedAtMs = new TreeMap<>();
    private int nextExpectedSeq;
    private boolean initialized;
    private long lastDeliverTime = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());

    private final ScheduledExecutorService scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread thread = new Thread(r, "reorder-flush");
        thread.setDaemon(true);
        return thread;
    });

    private final AtomicReference<Consumer<Map.Entry<Integer, byte[]>>> deliverCallback =
            new AtomicReference<>(null);

    public ReorderBuffer() {
        scheduler.scheduleAtFixedRate(
                this::backgroundFlush,
                FLUSH_CHECK_INTERVAL_MS,
                FLUSH_CHECK_INTERVAL_MS,
                TimeUnit.MILLISECONDS
        );
    }

    public void setDeliverCallback(Consumer<Map.Entry<Integer, byte[]>> callback) {
        deliverCallback.compareAndSet(null, callback);
    }

    public synchronized void addAndDeliver(int seq, byte[] data) {
        Consumer<Map.Entry<Integer, byte[]>> callback = deliverCallback.get();
        if (callback == null) {
            throw new IllegalStateException("deliver callback is not set");
        }
        deliverReady(add(seq, data), callback);
    }

    public synchronized List<Map.Entry<Integer, byte[]>> add(int seq, byte[] data) {
        List<Map.Entry<Integer, byte[]>> readyList = new ArrayList<>();

        if (!initialized) {
            initialized = true;
            nextExpectedSeq = seq;
            readyList.add(entry(seq, data));
            nextExpectedSeq = seq + 1;
            lastDeliverTime = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
            readyList.addAll(drainContinuous());
            readyList.addAll(drainExpiredQueuedPackets(TimeUnit.NANOSECONDS.toMillis(System.nanoTime())));
            return readyList;
        }

        if (seq == nextExpectedSeq) {
            readyList.add(entry(seq, data));
            nextExpectedSeq = seq + 1;
            lastDeliverTime = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
            readyList.addAll(drainContinuous());
            readyList.addAll(drainExpiredQueuedPackets(TimeUnit.NANOSECONDS.toMillis(System.nanoTime())));
            return readyList;
        }

        if (isOlderThan(seq, nextExpectedSeq)) {
            if (!buffer.containsKey(seq)) {
                readyList.add(entry(seq, data));
            }
            return readyList;
        }

        if (buffer.containsKey(seq)) {
            return readyList;
        }

        long now = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
        buffer.put(seq, data);
        bufferQueuedAtMs.put(seq, now);
        readyList.addAll(drainExpiredQueuedPackets(now));

        if (buffer.size() >= MAX_BUFFER_SIZE) {
            readyList.addAll(skipToMinAndDrainContinuous());
        }
        return readyList;
    }

    public synchronized void reset() {
        buffer.clear();
        bufferQueuedAtMs.clear();
        initialized = false;
        lastDeliverTime = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
        deliverCallback.set(null);
    }

    public synchronized int getBufferedSize() {
        return buffer.size();
    }

    public void shutdown() {
        scheduler.shutdownNow();
    }

    private List<Map.Entry<Integer, byte[]>> drainContinuous() {
        List<Map.Entry<Integer, byte[]>> readyList = new ArrayList<>();
        while (!buffer.isEmpty() && buffer.containsKey(nextExpectedSeq)) {
            int seq = nextExpectedSeq;
            byte[] data = buffer.remove(seq);
            bufferQueuedAtMs.remove(seq);
            readyList.add(entry(seq, data));
            nextExpectedSeq = seq + 1;
        }
        if (!readyList.isEmpty()) {
            lastDeliverTime = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
        }
        return readyList;
    }

    private List<Map.Entry<Integer, byte[]>> skipToMinAndDrainContinuous() {
        if (buffer.isEmpty()) {
            return new ArrayList<>();
        }
        nextExpectedSeq = buffer.keySet().stream().min((a, b) -> Integer.compareUnsigned(a - nextExpectedSeq, b - nextExpectedSeq)).get();
        return drainContinuous();
    }

    private List<Map.Entry<Integer, byte[]>> drainExpiredQueuedPackets(long nowMs) {
        List<Map.Entry<Integer, byte[]>> readyList = new ArrayList<>();
        while (!buffer.isEmpty() && hasExpiredQueuedPacket(nowMs)) {
            readyList.addAll(skipToMinAndDrainContinuous());
        }
        return readyList;
    }

    private boolean hasExpiredQueuedPacket(long nowMs) {
        for (Long queuedAtMs : bufferQueuedAtMs.values()) {
            if (nowMs - queuedAtMs >= MAX_TOTAL_QUEUE_MS) {
                return true;
            }
        }
        return false;
    }

    private void backgroundFlush() {
        synchronized (this) {
            if (buffer.isEmpty()) {
                return;
            }

            Consumer<Map.Entry<Integer, byte[]>> callback = deliverCallback.get();
            if (callback == null) {
                return;
            }

            long now = TimeUnit.NANOSECONDS.toMillis(System.nanoTime());
            boolean shouldFlushGap = now - lastDeliverTime > FLUSH_TIMEOUT_MS;
            boolean hasExpiredPacket = hasExpiredQueuedPacket(now);
            if (!shouldFlushGap && !hasExpiredPacket) {
                return;
            }

            List<Map.Entry<Integer, byte[]>> readyList = new ArrayList<>();
            if (shouldFlushGap) {
                readyList.addAll(skipToMinAndDrainContinuous());
            }
            readyList.addAll(drainExpiredQueuedPackets(now));
            deliverReady(readyList, callback);
        }
    }

    private void deliverReady(List<Map.Entry<Integer, byte[]>> readyList,
                              Consumer<Map.Entry<Integer, byte[]>> callback) {
        for (Map.Entry<Integer, byte[]> ready : readyList) {
            callback.accept(ready);
        }
    }

    private Map.Entry<Integer, byte[]> entry(int seq, byte[] data) {
        return new AbstractMap.SimpleImmutableEntry<>(seq, data);
    }

    private boolean isOlderThan(int seq, int base) {
        int diff = seq - base;
        return diff < 0;
    }
}
