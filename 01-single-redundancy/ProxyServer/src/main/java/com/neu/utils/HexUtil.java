package com.neu.utils;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.Arrays;

public class HexUtil {
    private final static String HEX = "0123456789abcdef";

    /**
     * 16进制字符串转字节数组
     *
     * @param hexString 16进制字符串
     * @return 转化后的字节数组
     */
    public static byte[] hexToByte(String hexString) {
        int len = hexString.length() / 2;
        byte[] result = new byte[len];
        for (int i = 0; i < len; i++) {
            result[i] = Integer.valueOf(hexString.substring(2 * i, 2 * i + 2), 16).byteValue();
        }
        return result;
    }

    /**
     * 字节数组转16进制字符串
     *
     * @param bytes 字节数组
     * @return 转化后的字符串
     */
    public static String byteToHex(byte[] bytes) {
        if (bytes == null) {
            return "";
        }
        StringBuilder result = new StringBuilder(2 * bytes.length);
        for (byte b : bytes) {
            result.append(HEX.charAt((b >> 4) & 0x0f)).append(HEX.charAt(b & 0x0f));
        }
        return result.toString();
    }

    public static InetAddress hex2SrcIP(String hex) {
        InetAddress inetAddress;
        try {
            inetAddress = InetAddress.getByAddress(HexUtil.hexToByte(hex.substring(24,32)));
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
        return inetAddress;
    }

    public  static InetAddress hex2DstIP(String hex) {
        InetAddress inetAddress;
        try {
            inetAddress = InetAddress.getByAddress(HexUtil.hexToByte(hex.substring(32,40)));
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
        return inetAddress;
    }


}