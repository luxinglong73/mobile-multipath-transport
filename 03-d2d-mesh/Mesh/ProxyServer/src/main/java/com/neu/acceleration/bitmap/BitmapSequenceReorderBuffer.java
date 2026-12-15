package com.neu.acceleration.bitmap;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/** A non-wrapping, bounded reorder buffer for Bitmap V2 data sequences. */
public final class BitmapSequenceReorderBuffer<T> {
    private final int maxWindow;
    private final long maxWaitMs;
    private final TreeMap<Integer, T> pending = new TreeMap<>();
    private int expectedSequence = 1;
    private long gapSince = -1L;

    public BitmapSequenceReorderBuffer(int maxWindow, long maxWaitMs) {
        if (maxWindow <= 0 || maxWaitMs < 0) {
            throw new IllegalArgumentException("Invalid Bitmap reorder window");
        }
        this.maxWindow = maxWindow;
        this.maxWaitMs = maxWaitMs;
    }

    public synchronized List<T> offer(int sequence, T value, long nowMs) {
        if (sequence <= 0 || value == null) {
            throw new IllegalArgumentException("Invalid Bitmap sequence packet");
        }
        if (sequence < expectedSequence || pending.containsKey(sequence)) {
            return new ArrayList<>();
        }

        pending.put(sequence, value);
        List<T> ready = drainContiguous();
        if (!ready.isEmpty()) {
            updateGap(nowMs);
            return ready;
        }
        if (gapSince < 0) {
            gapSince = nowMs;
        }
        if (pending.size() >= maxWindow) {
            return skipGapAndDrain(nowMs);
        }
        return ready;
    }

    public synchronized List<T> flushExpired(long nowMs) {
        if (!hasGap() || nowMs - gapSince < maxWaitMs) {
            return new ArrayList<>();
        }
        return skipGapAndDrain(nowMs);
    }

    private List<T> skipGapAndDrain(long nowMs) {
        Map.Entry<Integer, T> first = pending.firstEntry();
        if (first == null) {
            gapSince = -1L;
            return new ArrayList<>();
        }
        expectedSequence = first.getKey();
        List<T> ready = drainContiguous();
        updateGap(nowMs);
        return ready;
    }

    private List<T> drainContiguous() {
        List<T> ready = new ArrayList<>();
        while (expectedSequence > 0) {
            T value = pending.remove(expectedSequence);
            if (value == null) {
                break;
            }
            ready.add(value);
            expectedSequence++;
        }
        return ready;
    }

    private void updateGap(long nowMs) {
        gapSince = pending.isEmpty() ? -1L : nowMs;
    }

    public synchronized boolean hasGap() {
        return !pending.isEmpty() && !pending.containsKey(expectedSequence);
    }

    public synchronized long remainingWaitMs(long nowMs) {
        if (!hasGap()) {
            return -1L;
        }
        return Math.max(0L, maxWaitMs - Math.max(0L, nowMs - gapSince));
    }

    public synchronized int size() {
        return pending.size();
    }

    public synchronized void reset() {
        pending.clear();
        expectedSequence = 1;
        gapSince = -1L;
    }
}
