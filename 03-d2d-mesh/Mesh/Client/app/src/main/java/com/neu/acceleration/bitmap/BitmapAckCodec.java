package com.neu.acceleration.bitmap;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Codec for the version-2 selective acknowledgement payload. */
public final class BitmapAckCodec {
    public static final int MAGIC = 0x424D5032; // BMP2
    public static final byte VERSION = 2;
    /**
     * Keep the selective-ACK range aligned with BitmapTxController's send
     * window.  A 256-bit ACK could describe only one eighth of the admitted
     * packets, so normal multipath reordering made older LTE packets disappear
     * from scheduler feedback before they were confirmed.
     */
    public static final short BITMAP_BITS = 2048;
    public static final int BITMAP_BYTES = BITMAP_BITS / 8;

    public static final byte FLAG_END_TO_END = 0x01;
    public static final byte FLAG_LOCAL_D2D = 0x02;

    /* magic/version/flags/bits + four integers + bitmap. */
    public static final int PAYLOAD_LENGTH = 24 + BITMAP_BYTES;

    private BitmapAckCodec() {
    }

    public static final class Ack {
        public final byte flags;
        public final int largestReceived;
        public final int windowBase;
        public final int echoSeq;
        public final int ackDelayMicros;
        private final byte[] bitmap;

        private Ack(byte flags, int largestReceived, int windowBase, int echoSeq,
                    int ackDelayMicros, byte[] bitmap) {
            this.flags = flags;
            this.largestReceived = largestReceived;
            this.windowBase = windowBase;
            this.echoSeq = echoSeq;
            this.ackDelayMicros = ackDelayMicros;
            this.bitmap = bitmap;
        }

        public boolean isEndToEnd() {
            return (flags & FLAG_END_TO_END) != 0;
        }

        public boolean isLocalD2d() {
            return (flags & FLAG_LOCAL_D2D) != 0;
        }

        public boolean acknowledges(int seq) {
            if (seq > 0 && seq == echoSeq) {
                return true;
            }
            long distance = (long) seq - (long) windowBase;
            return distance >= 0 && distance < BITMAP_BITS
                    && (bitmap[(int) distance >>> 3] & (1 << ((int) distance & 7))) != 0;
        }

        public byte[] bitmapCopy() {
            return bitmap.clone();
        }
    }

    public static byte[] encode(byte flags, int largestReceived, int windowBase,
                                int echoSeq, int ackDelayMicros, byte[] bitmap) {
        if (bitmap == null || bitmap.length != BITMAP_BYTES) {
            throw new IllegalArgumentException("Bitmap must contain exactly " + BITMAP_BYTES + " bytes");
        }
        ByteBuffer buffer = ByteBuffer.allocate(PAYLOAD_LENGTH).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(MAGIC);
        buffer.put(VERSION);
        buffer.put(flags);
        buffer.putShort(BITMAP_BITS);
        buffer.putInt(largestReceived);
        buffer.putInt(windowBase);
        buffer.putInt(echoSeq);
        buffer.putInt(Math.max(0, ackDelayMicros));
        buffer.put(bitmap);
        return buffer.array();
    }

    public static Ack decode(byte[] payload) {
        if (payload == null || payload.length != PAYLOAD_LENGTH) {
            throw new IllegalArgumentException("Invalid Bitmap V2 ACK length: "
                    + (payload == null ? -1 : payload.length));
        }
        ByteBuffer buffer = ByteBuffer.wrap(payload).order(ByteOrder.BIG_ENDIAN);
        if (buffer.getInt() != MAGIC) {
            throw new IllegalArgumentException("Invalid Bitmap V2 ACK magic");
        }
        if (buffer.get() != VERSION) {
            throw new IllegalArgumentException("Unsupported Bitmap V2 ACK version");
        }
        byte flags = buffer.get();
        if (buffer.getShort() != BITMAP_BITS) {
            throw new IllegalArgumentException("Unsupported Bitmap V2 ACK bitmap width");
        }
        int largestReceived = buffer.getInt();
        int windowBase = buffer.getInt();
        int echoSeq = buffer.getInt();
        int ackDelayMicros = buffer.getInt();
        if (largestReceived < 0 || windowBase <= 0 || echoSeq < 0 || ackDelayMicros < 0
                || (largestReceived > 0 && windowBase > largestReceived)) {
            throw new IllegalArgumentException("Invalid Bitmap V2 ACK fields");
        }
        byte[] bitmap = new byte[BITMAP_BYTES];
        buffer.get(bitmap);
        return new Ack(flags, largestReceived, windowBase, echoSeq, ackDelayMicros, bitmap);
    }
}
