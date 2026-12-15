package com.neu.entities;

public class PacketAttribute {
    public enum packetType {
        DATAPKG((byte) 0),
        PROBEPKG((byte) 1),
        ACKPKG((byte) 2),
        NAKPKG((byte) 3),
        RETRANS((byte) 4),
        FIN((byte) 5),
        LINK((byte) 6),
        RELINK((byte) 7),
        PATHCTRL((byte) 8),
        PEERHELLO((byte) 9),
        /** ETA V2 feedback emitted only after a packet is written to TUN. */
        DELIVERY_ACK((byte) 10);

        public byte t;

        packetType(byte t) {
            this.t = t;
        }
    }

    public static final int TOTAL_PACKET = 20000;
    public static final int BUF_LENGTH = 65535;
    public static final int IP_HEADER = 20;
    public static final int TCP_HEADER = 20;
    public static final int UDP_HEADER = 8;
}
