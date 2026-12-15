package com.neu.tun;

import java.io.IOException;

// 之前测试用遗留下来的类，暂时没有用到
public class ToyVpnServer {

    // packet转16进制用的
    private static final char[] HEX_CHAR = {'0', '1', '2', '3', '4', '5', '6',
            '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'};
    public static String toHexString(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        int num;
        for (byte b: bytes) {
            num = b < 0 ? 256+b : b;
            sb.append(HEX_CHAR[num/16]).append(HEX_CHAR[num % 16]);
            sb.append(' ');
        }
        return sb.toString();
    }

    public static void main(String args[])
    {
        // server主要部分
        try {
            Server.serverMain();
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

}