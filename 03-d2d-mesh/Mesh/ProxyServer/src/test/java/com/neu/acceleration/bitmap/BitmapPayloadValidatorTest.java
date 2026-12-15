package com.neu.acceleration.bitmap;

import org.junit.Test;

import java.net.InetAddress;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class BitmapPayloadValidatorTest {
    @Test
    public void acceptsOnlyWellFormedMappedIpv4() throws Exception {
        byte[] packet = new byte[20];
        packet[0] = 0x45;
        packet[2] = 0;
        packet[3] = 20;
        packet[12] = 10;
        packet[13] = 0;
        packet[14] = 0;
        packet[15] = 2;
        assertTrue(BitmapPayloadValidator.isValidIpv4(packet,
                InetAddress.getByName("10.0.0.2")));
        packet[0] = 0x60;
        assertFalse(BitmapPayloadValidator.isValidIpv4(packet,
                InetAddress.getByName("10.0.0.2")));
    }
}
