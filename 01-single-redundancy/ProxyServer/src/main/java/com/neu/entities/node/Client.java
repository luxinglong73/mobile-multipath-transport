package com.neu.entities.node;

import java.net.InetAddress;
import java.net.UnknownHostException;

public class Client {

    //客户端地址（未知）
    static InetAddress ClientIP=null;

    //客户端双路连接端口（未知）
    static int wifiPort=0;
    static int ltePort=0;

    public static InetAddress getClientIP() {
        return ClientIP;
    }
    public static void setClientIP(InetAddress clientIP) {
        ClientIP = clientIP;
    }

    public static int getWifiPort() {
        return wifiPort;
    }

    public static void setWifiPort(int wifiPort) {
        Client.wifiPort = wifiPort;
    }

    public static int getLtePort() {
        return ltePort;
    }

    public static void setLtePort(int ltePort) {
        Client.ltePort = ltePort;
    }
}
