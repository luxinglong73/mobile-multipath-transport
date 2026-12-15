package com.neu.speedtest;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

final class SpeedTestProtocol {
    static final String TCP_MAGIC = "SPT2";
    static final int UDP_MAGIC = 0x53505432;
    static final byte UPLOAD = 1;
    static final byte DOWNLOAD = 2;
    static final byte UDP_START = 1;
    static final byte UDP_DATA = 2;
    static final byte UDP_END = 3;
    static final byte UDP_RESULT = 4;
    static final int UDP_HEADER_BYTES = 24;

    private SpeedTestProtocol() {
    }

    static ByteBuffer udpPacket(int session, byte type, byte direction, int seq,
                                int durationMs, int packetBytes) {
        int size = Math.max(UDP_HEADER_BYTES, packetBytes);
        ByteBuffer buffer = ByteBuffer.allocate(size).order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(UDP_MAGIC);
        buffer.putInt(session);
        buffer.put(type);
        buffer.put(direction);
        buffer.putShort((short) 0);
        buffer.putInt(seq);
        buffer.putInt(durationMs);
        buffer.putInt(size);
        while (buffer.hasRemaining()) {
            buffer.put((byte) (seq * 31 + buffer.position()));
        }
        buffer.flip();
        return buffer;
    }

    static UdpHeader readUdpHeader(byte[] data, int length) {
        if (length < UDP_HEADER_BYTES) return null;
        ByteBuffer buffer = ByteBuffer.wrap(data, 0, length).order(ByteOrder.BIG_ENDIAN);
        if (buffer.getInt() != UDP_MAGIC) return null;
        return new UdpHeader(buffer.getInt(), buffer.get(), buffer.get(),
                buffer.getShort(), buffer.getInt(), buffer.getInt(), buffer.getInt());
    }

    static ByteBuffer udpResult(int session, byte direction, long bytes,
                                long packets, long elapsedMs) {
        ByteBuffer buffer = ByteBuffer.allocate(UDP_HEADER_BYTES + 24)
                .order(ByteOrder.BIG_ENDIAN);
        buffer.putInt(UDP_MAGIC);
        buffer.putInt(session);
        buffer.put(UDP_RESULT);
        buffer.put(direction);
        buffer.putShort((short) 0);
        buffer.putInt(0);
        buffer.putInt((int) Math.min(Integer.MAX_VALUE, elapsedMs));
        buffer.putInt(UDP_HEADER_BYTES + 24);
        buffer.putLong(bytes);
        buffer.putLong(packets);
        buffer.putLong(elapsedMs);
        buffer.flip();
        return buffer;
    }

    static UdpResult readUdpResult(byte[] data, int length) {
        if (length < UDP_HEADER_BYTES + 24) return null;
        UdpHeader header = readUdpHeader(data, length);
        if (header == null || header.type != UDP_RESULT) return null;
        ByteBuffer buffer = ByteBuffer.wrap(data, UDP_HEADER_BYTES, 24)
                .order(ByteOrder.BIG_ENDIAN);
        return new UdpResult(buffer.getLong(), buffer.getLong(), buffer.getLong());
    }

    static final class UdpResult {
        final long bytes;
        final long packets;
        final long elapsedMs;

        UdpResult(long bytes, long packets, long elapsedMs) {
            this.bytes = bytes;
            this.packets = packets;
            this.elapsedMs = elapsedMs;
        }
    }

    static final class UdpHeader {
        final int session;
        final byte type;
        final byte direction;
        final short flags;
        final int seq;
        final int durationMs;
        final int packetBytes;

        UdpHeader(int session, byte type, byte direction, short flags,
                  int seq, int durationMs, int packetBytes) {
            this.session = session;
            this.type = type;
            this.direction = direction;
            this.flags = flags;
            this.seq = seq;
            this.durationMs = durationMs;
            this.packetBytes = packetBytes;
        }
    }
}
