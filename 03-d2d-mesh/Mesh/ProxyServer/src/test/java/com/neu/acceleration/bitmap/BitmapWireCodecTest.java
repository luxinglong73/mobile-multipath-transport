package com.neu.acceleration.bitmap;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class BitmapWireCodecTest {
    @Test
    public void encodesTheSendWindowSizedV2Payload() {
        BitmapAckState state = new BitmapAckState();
        BitmapAckState.AcceptResult accepted = state.accept(7, false);
        byte[] encoded = BitmapWireCodec.encodeAck(
                state.snapshot(7, System.nanoTime(), System.nanoTime() - 1000));
        assertEquals(BitmapWireCodec.PAYLOAD_BYTES, encoded.length);

        BitmapWireCodec.Frame decoded = BitmapWireCodec.decodeAck(encoded);
        assertEquals(7, decoded.getLargestReceived());
        assertEquals(7, decoded.getEchoSeq());
        assertTrue((decoded.getFlags() & BitmapWireCodec.FLAG_END_TO_END) != 0);
        assertEquals(BitmapWireCodec.BITMAP_BITS, decoded.getBitmap().length * 8);
        assertTrue(accepted.isFirstSeen());
    }
}
