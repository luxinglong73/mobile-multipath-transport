package com.neu.entities;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;
public final class Ipv4Packet {
    public static boolean valid(byte[] p) {
        if (p == null || p.length < 20 || (p[0] & 0xf0) != 0x40) return false;
        int header = (p[0] & 15) * 4;
        int total = ((p[2] & 255) << 8) | (p[3] & 255);
        return header >= 20 && total >= header && total == p.length;
    }
    public static InetAddress address(byte[] p, int offset) {
        if (!valid(p)) return null;
        try { return InetAddress.getByAddress(Arrays.copyOfRange(p, offset, offset + 4)); }
        catch (UnknownHostException impossible) { throw new AssertionError(impossible); }
    }
}
