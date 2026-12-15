package com.neu.acceleration.eta;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * ETA V2-only bounded sequence buffer.  The legacy SequenceReorderBuffer is
 * intentionally untouched so V1/legacy experiments retain their exact
 * 512-packet/120-ms behavior.
 */
public final class EtaV2SequenceReorderBuffer<T> {
    private static final int SEQUENCE_WRAP = 1_000_000;

    private final int maxWindow;
    private final long maxWaitMs;
    private final TreeMap<Integer, T> pending = new TreeMap<>();
    private int expectedSequence = 1;
    private long gapSince = -1L;

    public EtaV2SequenceReorderBuffer(int maxWindow, long maxWaitMs) {
        if (maxWindow <= 0 || maxWaitMs < 0) {
            throw new IllegalArgumentException("Invalid ETA V2 reorder configuration");
        }
        this.maxWindow = maxWindow;
        this.maxWaitMs = maxWaitMs;
    }

    public synchronized OfferResult<T> offer(int sequence, T value, long nowMs) {
        if (sequence < 0 || sequence >= SEQUENCE_WRAP || value == null) {
            throw new IllegalArgumentException("Invalid sequence packet");
        }
        if (sequence == 0 && expectedSequence > SEQUENCE_WRAP - maxWindow) {
            pending.clear();
            expectedSequence = 0;
            gapSince = -1L;
        }
        if (sequence < expectedSequence || pending.containsKey(sequence)) {
            return new OfferResult<>(false, new ArrayList<T>());
        }

        pending.put(sequence, value);
        List<T> ready = drainContiguous();
        updateGap(nowMs);
        if (pending.size() >= maxWindow && hasGap()) {
            ready.addAll(skipGapAndDrain(nowMs));
        }
        return new OfferResult<>(true, ready);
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
        if (pending.isEmpty() || pending.containsKey(expectedSequence)) {
            gapSince = -1L;
        } else if (gapSince < 0L) {
            gapSince = nowMs;
        }
    }

    public synchronized boolean hasGap() {
        return !pending.isEmpty() && !pending.containsKey(expectedSequence);
    }

    public synchronized int size() {
        return pending.size();
    }

    public synchronized int nextExpectedSequence() {
        return expectedSequence;
    }

    public synchronized long oldestGapWaitMs(long nowMs) {
        if (!hasGap() || gapSince < 0L) {
            return 0L;
        }
        return Math.max(0L, nowMs - gapSince);
    }

    public synchronized Feedback snapshot(long nowMs) {
        return new Feedback(nextExpectedSequence(), size(), oldestGapWaitMs(nowMs));
    }

    public synchronized void reset() {
        pending.clear();
        expectedSequence = 1;
        gapSince = -1L;
    }

    public static final class OfferResult<T> {
        private final boolean accepted;
        private final List<T> ready;

        private OfferResult(boolean accepted, List<T> ready) {
            this.accepted = accepted;
            this.ready = ready;
        }

        public boolean isAccepted() {
            return accepted;
        }

        public List<T> getReady() {
            return ready;
        }
    }

    public static final class Feedback {
        public final int nextExpectedSeq;
        public final int reorderQueueLength;
        public final long oldestGapWaitMs;

        private Feedback(int nextExpectedSeq, int reorderQueueLength, long oldestGapWaitMs) {
            this.nextExpectedSeq = nextExpectedSeq;
            this.reorderQueueLength = reorderQueueLength;
            this.oldestGapWaitMs = oldestGapWaitMs;
        }
    }
}
