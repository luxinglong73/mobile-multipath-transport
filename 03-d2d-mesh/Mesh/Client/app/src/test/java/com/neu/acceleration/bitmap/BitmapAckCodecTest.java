package com.neu.acceleration.bitmap;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BitmapAckCodecTest {
    @Test
    public void roundTripPreservesFieldsAndBitBoundaries() {
        byte[] bits = new byte[BitmapAckCodec.BITMAP_BYTES];
        bits[0] = 0x01;
        bits[bits.length - 1] = (byte) 0x80;
        int largest = 45 + BitmapAckCodec.BITMAP_BITS - 1;
        byte[] wire = BitmapAckCodec.encode(BitmapAckCodec.FLAG_END_TO_END,
                largest, 45, 99, 1234, bits);

        assertEquals(BitmapAckCodec.PAYLOAD_LENGTH, wire.length);
        BitmapAckCodec.Ack ack = BitmapAckCodec.decode(wire);
        assertEquals(largest, ack.largestReceived);
        assertEquals(45, ack.windowBase);
        assertEquals(99, ack.echoSeq);
        assertEquals(1234, ack.ackDelayMicros);
        assertTrue(ack.acknowledges(45));
        assertTrue(ack.acknowledges(largest));
        assertFalse(ack.acknowledges(46));
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsWrongLength() {
        BitmapAckCodec.decode(new byte[BitmapAckCodec.PAYLOAD_LENGTH - 1]);
    }

    @Test(expected = IllegalArgumentException.class)
    public void rejectsWrongMagic() {
        byte[] wire = BitmapAckCodec.encode(BitmapAckCodec.FLAG_END_TO_END,
                1, 1, 1, 0, new byte[BitmapAckCodec.BITMAP_BYTES]);
        wire[0] = 0;
        BitmapAckCodec.decode(wire);
    }

    @Test
    public void localAckIsNotEndToEnd() {
        BitmapAckCodec.Ack ack = BitmapAckCodec.decode(BitmapAckCodec.encode(
                BitmapAckCodec.FLAG_LOCAL_D2D, 1, 1, 1, 0,
                new byte[BitmapAckCodec.BITMAP_BYTES]));
        assertFalse(ack.isEndToEnd());
        assertTrue(ack.isLocalD2d());
    }

    @Test
    public void zeroBitmapAndZeroEchoDoNotAcknowledge() {
        BitmapAckCodec.Ack ack = BitmapAckCodec.decode(BitmapAckCodec.encode(
                BitmapAckCodec.FLAG_END_TO_END, 10, 10, 0, 0,
                new byte[BitmapAckCodec.BITMAP_BYTES]));
        assertFalse(ack.acknowledges(10));
    }

    @Test
    public void txControllerAckIsIdempotentAndConnScoped() throws Exception {
        BitmapTxController controller = BitmapTxController.getInstance();
        controller.start(77);
        controller.acquire();
        HonHdr dataHdr = new HonHdr(PacketAttribute.packetType.DATAPKG,
                HonHdr.PATH_LTE, BitmapAckCodec.MAGIC, 2, 10, 77, 0);
        HonData data = new HonData(dataHdr, new byte[]{1, 2, 3});
        controller.register(data);
        controller.onSent(data, true);

        HonHdr ackHdr = new HonHdr(PacketAttribute.packetType.ACKPKG,
                HonHdr.PATH_LTE, BitmapAckCodec.MAGIC, 2, 0, 77, 0);
        byte[] bits = new byte[BitmapAckCodec.BITMAP_BYTES];
        bits[0] = 1;
        HonData ack = new HonData(ackHdr, BitmapAckCodec.encode(
                BitmapAckCodec.FLAG_END_TO_END, 10, 10, 0, 0, bits));
        assertEquals(1, controller.onAck(ack));
        assertEquals(0, controller.onAck(ack));
        assertEquals(0, controller.getOutstanding());
        controller.close();
    }
}
