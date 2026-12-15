package com.neu.acceleration.bitmap;

import java.util.Map;
import java.util.TreeMap;

/**
 * Bounded receive state for Bitmap V2.  It deliberately has no cumulative
 * ACK. A rotating send-window-sized range is generated from largestReceived, so a
 * single missing sequence cannot permanently freeze the sender.
 */
public final class BitmapAckState {
    public static final int SEND_WINDOW = 2_048;
    public static final int RETAINED_SEQUENCE_LIMIT = 16_384;
    private final TreeMap<Integer, Status> received = new TreeMap<>();
    private int largestReceived;

    public synchronized AcceptResult accept(int sequence, boolean tombstone) {
        if (sequence <= 0) {
            return AcceptResult.rejected(sequence, snapshot(0L, 0L));
        }

        if (largestReceived > 0 && sequence > largestReceived + SEND_WINDOW) {
            Snapshot out = snapshot(sequence, BitmapWireCodec.FLAG_OUT_OF_WINDOW, 0L, 0L);
            return new AcceptResult(false, false, false, false, out);
        }

        if (largestReceived > RETAINED_SEQUENCE_LIMIT
                && sequence < largestReceived - RETAINED_SEQUENCE_LIMIT) {
            Snapshot old = snapshot(sequence, BitmapWireCodec.FLAG_OLD_SEQUENCE, 0L, 0L);
            return new AcceptResult(false, true, true, false, old);
        }

        Status previous = received.get(sequence);
        if (previous != null) {
            byte flags = BitmapWireCodec.FLAG_DUPLICATE;
            if (previous == Status.TOMBSTONE) {
                flags |= BitmapWireCodec.FLAG_TOMBSTONE;
            }
            return new AcceptResult(false, true, false, false,
                    snapshot(sequence, flags, 0L, 0L));
        }

        received.put(sequence, tombstone ? Status.TOMBSTONE : Status.VALID);
        if (sequence > largestReceived) {
            largestReceived = sequence;
        }
        prune();
        byte flags = tombstone ? BitmapWireCodec.FLAG_TOMBSTONE : 0;
        return new AcceptResult(true, false, false, tombstone,
                snapshot(sequence, flags, 0L, 0L));
    }

    public synchronized Snapshot snapshot(long nowNano, long firstReceiveNano) {
        return snapshot(0, (byte) 0, nowNano, firstReceiveNano);
    }

    public synchronized Snapshot snapshot(int echoSeq, long nowNano, long firstReceiveNano) {
        return snapshot(echoSeq, (byte) 0, nowNano, firstReceiveNano);
    }

    private Snapshot snapshot(int echoSeq, byte extraFlags, long nowNano, long firstReceiveNano) {
        int base = Math.max(1, largestReceived - BitmapWireCodec.BITMAP_BITS + 1);
        byte[] bitmap = new byte[BitmapWireCodec.BITMAP_BYTES];
        // Only entries that can be represented belong in the snapshot.  This
        // also bounds ACK construction to BITMAP_BITS instead of scanning the
        // full retained history for every batch.
        if (largestReceived >= base) {
            for (Map.Entry<Integer, Status> entry
                    : received.subMap(base, true, largestReceived, true).entrySet()) {
                int seq = entry.getKey();
                int offset = seq - base;
                if (offset >= 0 && offset < BitmapWireCodec.BITMAP_BITS) {
                    bitmap[offset / 8] |= (byte) (1 << (offset % 8));
                }
            }
        }
        int delayMicros = 0;
        if (nowNano > 0L && firstReceiveNano > 0L && nowNano >= firstReceiveNano) {
            long micros = (nowNano - firstReceiveNano) / 1000L;
            delayMicros = micros > Integer.MAX_VALUE ? Integer.MAX_VALUE : (int) micros;
        }
        return new Snapshot((byte) (BitmapWireCodec.FLAG_END_TO_END | extraFlags), largestReceived, base, echoSeq,
                delayMicros, bitmap);
    }

    private void prune() {
        int floor = Math.max(1, largestReceived - RETAINED_SEQUENCE_LIMIT + 1);
        while (!received.isEmpty() && received.firstKey() < floor) {
            received.pollFirstEntry();
        }
    }

    public synchronized int getLargestReceived() { return largestReceived; }
    public synchronized int size() { return received.size(); }

    /** Undo a first receipt when the packet could not be written to TUN. */
    public synchronized void rollbackFirstSeen(int sequence) {
        if (received.remove(sequence) == null) {
            return;
        }
        if (sequence == largestReceived) {
            largestReceived = received.isEmpty() ? 0 : received.lastKey();
        }
    }

    public synchronized void reset() {
        received.clear();
        largestReceived = 0;
    }

    private enum Status { VALID, TOMBSTONE }

    public static final class AcceptResult {
        private final boolean firstSeen;
        private final boolean duplicate;
        private final boolean oldSequence;
        private final boolean tombstone;
        private final Snapshot snapshot;

        private AcceptResult(boolean firstSeen, boolean duplicate, boolean oldSequence,
                             boolean tombstone, Snapshot snapshot) {
            this.firstSeen = firstSeen;
            this.duplicate = duplicate;
            this.oldSequence = oldSequence;
            this.tombstone = tombstone;
            this.snapshot = snapshot;
        }

        private static AcceptResult rejected(int seq, Snapshot snapshot) {
            return new AcceptResult(false, false, false, true, snapshot);
        }

        public boolean isFirstSeen() { return firstSeen; }
        public boolean isDuplicate() { return duplicate; }
        public boolean isOldSequence() { return oldSequence; }
        public boolean isTombstone() { return tombstone; }
        public Snapshot getSnapshot() { return snapshot; }
    }

    public static final class Snapshot {
        private final byte flags;
        private final int largestReceived;
        private final int windowBase;
        private final int echoSeq;
        private final int ackDelayMicros;
        private final byte[] bitmap;

        private Snapshot(byte flags, int largestReceived, int windowBase, int echoSeq,
                         int ackDelayMicros, byte[] bitmap) {
            this.flags = flags;
            this.largestReceived = largestReceived;
            this.windowBase = windowBase;
            this.echoSeq = echoSeq;
            this.ackDelayMicros = ackDelayMicros;
            this.bitmap = bitmap;
        }

        public byte getFlags() { return flags; }
        public int getLargestReceived() { return largestReceived; }
        public int getWindowBase() { return windowBase; }
        public int getEchoSeq() { return echoSeq; }
        public int getAckDelayMicros() { return ackDelayMicros; }
        public byte[] getBitmap() { return bitmap.clone(); }
    }
}
