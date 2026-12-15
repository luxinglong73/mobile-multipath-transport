package com.neu.entities;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class PeerHelloPacketTypeTest {
    @Test
    public void peerHelloKeepsHeaderLengthAndParsesTypeNine() {
        HonHdr original = new HonHdr(
            PacketAttribute.packetType.PEERHELLO, HonHdr.PATH_D2D_1, 1, 2, 3, 4, 5);

        byte[] bytes = original.toByteArray();
        HonHdr decoded = new HonHdr(bytes);

        assertEquals(30, bytes.length);
        assertEquals(9, bytes[24]);
        assertEquals(PacketAttribute.packetType.PEERHELLO, decoded.getType());
    }
}
