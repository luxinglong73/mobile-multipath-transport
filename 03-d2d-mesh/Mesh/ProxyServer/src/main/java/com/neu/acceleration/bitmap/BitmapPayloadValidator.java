package com.neu.acceleration.bitmap;

import java.net.InetAddress;

/** Validates only the IPv4 packets that may be delivered to the proxy TUN. */
public final class BitmapPayloadValidator {
    private BitmapPayloadValidator() {
    }

    public static boolean isValidIpv4(byte[] packet, InetAddress mappedIP) {
        if (packet == null || packet.length < 20 || mappedIP == null) {
            return false;
        }
        int version = (packet[0] >>> 4) & 0x0f;
        int ihl = (packet[0] & 0x0f) * 4;
        if (version != 4 || ihl < 20 || ihl > packet.length) {
            return false;
        }
        int totalLength = ((packet[2] & 0xff) << 8) | (packet[3] & 0xff);
        if (totalLength < ihl || totalLength > packet.length) {
            return false;
        }
        byte[] source = new byte[]{packet[12], packet[13], packet[14], packet[15]};
        try {
            return mappedIP.equals(InetAddress.getByAddress(source));
        } catch (Exception e) {
            return false;
        }
    }

    public static InetAddress destination(byte[] packet) {
        if (!isValidIpv4WithoutSourceCheck(packet)) {
            return null;
        }
        try {
            return InetAddress.getByAddress(new byte[]{packet[16], packet[17], packet[18], packet[19]});
        } catch (Exception e) {
            return null;
        }
    }

    private static boolean isValidIpv4WithoutSourceCheck(byte[] packet) {
        if (packet == null || packet.length < 20 || ((packet[0] >>> 4) & 0x0f) != 4) {
            return false;
        }
        int ihl = (packet[0] & 0x0f) * 4;
        int totalLength = ((packet[2] & 0xff) << 8) | (packet[3] & 0xff);
        return ihl >= 20 && ihl <= packet.length && totalLength >= ihl && totalLength <= packet.length;
    }
}
