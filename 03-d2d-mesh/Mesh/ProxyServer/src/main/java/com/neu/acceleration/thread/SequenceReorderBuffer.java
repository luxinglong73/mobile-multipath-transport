package com.neu.acceleration.thread;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

public class SequenceReorderBuffer<T> {
    private static final int SEQUENCE_WRAP = 1_000_000;

    private final int maxWindow;
    private final long maxWaitMs;
    private final TreeMap<Integer, T> pending = new TreeMap<>();
    private int expectedSequence = 1;
    private long gapSince = -1;

    public SequenceReorderBuffer(int maxWindow, long maxWaitMs) {
        if (maxWindow <= 0 || maxWaitMs < 0) {
            throw new IllegalArgumentException("Invalid reorder window");
        }
        this.maxWindow = maxWindow;
        this.maxWaitMs = maxWaitMs;
    }

    public synchronized List<T> offer(int sequence, T value, long nowMs) {
        if (sequence < 0 || sequence >= SEQUENCE_WRAP || value == null) {
            throw new IllegalArgumentException("Invalid sequence packet");
        }
        if (sequence == 0 && expectedSequence > SEQUENCE_WRAP - maxWindow) {
            pending.clear();
            expectedSequence = 0;
            gapSince = -1;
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
            gapSince = -1;
            return new ArrayList<>();
        }
        expectedSequence = first.getKey();
        List<T> ready = drainContiguous();
        updateGap(nowMs);
        return ready;
    }

    private List<T> drainContiguous() {
        List<T> ready = new ArrayList<>();
        while (true) {
            T value = pending.remove(expectedSequence);
            if (value == null) {
                break;
            }
            ready.add(value);
            expectedSequence++;
            if (expectedSequence >= SEQUENCE_WRAP) {
                expectedSequence = 0;
            }
        }
        return ready;
    }

    private void updateGap(long nowMs) {
        gapSince = pending.isEmpty() ? -1 : nowMs;
    }

    public synchronized boolean hasGap() {
        return !pending.isEmpty() && !pending.containsKey(expectedSequence);
    }

    public synchronized int size() {
        return pending.size();
    }

    public synchronized void reset() {
        pending.clear();
        expectedSequence = 1;
        gapSince = -1;
    }
}

