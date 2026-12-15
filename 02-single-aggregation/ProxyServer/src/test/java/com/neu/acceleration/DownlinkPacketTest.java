package com.neu.acceleration;

import org.junit.Test;
import static org.junit.Assert.*;

public class DownlinkPacketTest {
    @Test
    public void extractsIpv4DestinationWithoutHexEncoding() throws Exception {
        byte[] packet = new byte[20];
        packet[0] = 0x45;
        packet[3] = 20; // valid IPv4 total length = 20 bytes
        packet[16] = 10;
        packet[19] = 2;
        assertEquals("10.0.0.2", Downlink.extractDstIP(packet).getHostAddress());

        byte[] zeroTotalLength = new byte[20];
        zeroTotalLength[0] = 0x45;
        assertNull(Downlink.extractDstIP(zeroTotalLength));
    }

    @Test
    public void rejectsTruncatedAndNonIpv4Packets() throws Exception {
        assertNull(Downlink.extractDstIP(new byte[8]));
        byte[] ipv6 = new byte[40];
        ipv6[0] = 0x60;
        assertNull(Downlink.extractDstIP(ipv6));
    }
}
