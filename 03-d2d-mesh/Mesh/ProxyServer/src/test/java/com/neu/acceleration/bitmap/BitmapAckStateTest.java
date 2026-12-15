package com.neu.acceleration.bitmap;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BitmapAckStateTest {
    @Test
    public void rotatingRangeAcknowledgesOutOfOrderPackets() {
        BitmapAckState state = new BitmapAckState();
        state.accept(1, false);
        state.accept(3, false);
        BitmapWireCodec.Frame frame = BitmapWireCodec.decodeAck(
                BitmapWireCodec.encodeAck(state.snapshot(3, 0, 0)));
        assertEquals(3, frame.getLargestReceived());
        assertEquals(1, frame.getWindowBase());
        assertTrue((frame.getBitmap()[0] & 0x01) != 0);
        assertFalse((frame.getBitmap()[0] & 0x02) != 0);
        assertTrue((frame.getBitmap()[0] & 0x04) != 0);
    }

    @Test
    public void duplicatesAreIdempotentAndExplicitlyEchoed() {
        BitmapAckState state = new BitmapAckState();
        state.accept(1, false);
        BitmapAckState.AcceptResult duplicate = state.accept(1, false);
        assertFalse(duplicate.isFirstSeen());
        assertTrue(duplicate.isDuplicate());
        assertEquals(1, duplicate.getSnapshot().getEchoSeq());
        assertEquals(1, state.size());
    }

    @Test
    public void oldSequenceIsRetainedAsAnExplicitEchoAfterRotation() {
        BitmapAckState state = new BitmapAckState();
        for (int i = 1; i <= BitmapAckState.RETAINED_SEQUENCE_LIMIT + 2; i++) {
            state.accept(i, false);
        }
        BitmapAckState.AcceptResult old = state.accept(1, false);
        assertTrue(old.isOldSequence());
        assertEquals(1, old.getSnapshot().getEchoSeq());
        assertTrue((old.getSnapshot().getFlags() & BitmapWireCodec.FLAG_OLD_SEQUENCE) != 0);
    }

    @Test
    public void firstReceiptBelowRotatingBitmapRequiresExplicitEcho() {
        BitmapAckState state = new BitmapAckState();
        state.accept(BitmapWireCodec.BITMAP_BITS + 44, false);

        BitmapAckState.AcceptResult slow = state.accept(1, false);

        assertTrue(slow.isFirstSeen());
        assertTrue(slow.getSnapshot().getWindowBase() > 1);
        assertEquals(1, slow.getSnapshot().getEchoSeq());
    }
}
