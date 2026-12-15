package com.neu.acceleration.bitmap;

import com.neu.entities.HonHdr;

import java.nio.ByteBuffer;

/**
 * Codec for Bitmap V2.  The magic is carried both in HonHdr.probeSeq and the
 * ACK payload. Data payloads remain the original IP packet. The ACK bitmap is
 * as wide as the sender's admitted in-flight window so ACK batching cannot
 * hide normally reordered packets from path-scheduler accounting.
 */
public final class BitmapWireCodec {
    public static final int MAGIC = 0x424D5032; // "BMP2"
    public static final int VERSION = 2;
    public static final int BITMAP_BITS = 2048;
    public static final int BITMAP_BYTES = BITMAP_BITS / 8;
    public static final int PAYLOAD_BYTES = 24 + BITMAP_BYTES;
    public static final int HEADER_PATH_SEQ = 2;

    public static final byte FLAG_END_TO_END = 0x01;
    public static final byte FLAG_LOCAL_D2D = 0x02;
    public static final byte FLAG_DUPLICATE = 0x04;
    public static final byte FLAG_OLD_SEQUENCE = 0x08;
    public static final byte FLAG_OUT_OF_WINDOW = 0x10;
    public static final byte FLAG_TOMBSTONE = 0x20;

    private BitmapWireCodec() {
    }

    public static boolean isBitmapPacket(HonHdr hdr) {
        return hdr != null && hdr.getProbeSeq() == MAGIC && hdr.getPathSeq() == HEADER_PATH_SEQ;
    }

    public static byte[] encodeAck(BitmapAckState.Snapshot snapshot) {
        if (snapshot == null) {
            throw new IllegalArgumentException("snapshot is required");
        }
        ByteBuffer buffer = ByteBuffer.allocate(PAYLOAD_BYTES);
        buffer.putInt(MAGIC);
        buffer.put((byte) VERSION);
        buffer.put(snapshot.getFlags());
        buffer.putShort((short) BITMAP_BITS);
        buffer.putInt(snapshot.getLargestReceived());
        buffer.putInt(snapshot.getWindowBase());
        buffer.putInt(snapshot.getEchoSeq());
        buffer.putInt(snapshot.getAckDelayMicros());
        byte[] bitmap = snapshot.getBitmap();
        if (bitmap.length != BITMAP_BYTES) {
            throw new IllegalArgumentException("bitmap must contain " + BITMAP_BITS + " bits");
        }
        buffer.put(bitmap);
        return buffer.array();
    }

    public static Frame decodeAck(byte[] payload) {
        if (payload == null || payload.length != PAYLOAD_BYTES) {
            throw new IllegalArgumentException("Bitmap V2 ACK payload must be "
                    + PAYLOAD_BYTES + " bytes");
        }
        ByteBuffer buffer = ByteBuffer.wrap(payload);
        int magic = buffer.getInt();
        if (magic != MAGIC) {
            throw new IllegalArgumentException("Invalid Bitmap V2 ACK magic");
        }
        int version = buffer.get() & 0xff;
        if (version != VERSION) {
            throw new IllegalArgumentException("Unsupported Bitmap V2 version: " + version);
        }
        byte flags = buffer.get();
        int bits = buffer.getShort() & 0xffff;
        if (bits != BITMAP_BITS) {
            throw new IllegalArgumentException("Unsupported Bitmap bitmap size: " + bits);
        }
        int largest = buffer.getInt();
        int base = buffer.getInt();
        int echo = buffer.getInt();
        int delay = buffer.getInt();
        byte[] bitmap = new byte[BITMAP_BYTES];
        buffer.get(bitmap);
        return new Frame(flags, largest, base, echo, delay, bitmap);
    }

    public static final class Frame {
        private final byte flags;
        private final int largestReceived;
        private final int windowBase;
        private final int echoSeq;
        private final int ackDelayMicros;
        private final byte[] bitmap;

        private Frame(byte flags, int largestReceived, int windowBase, int echoSeq,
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
