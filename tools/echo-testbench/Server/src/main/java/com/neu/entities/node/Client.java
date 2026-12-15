package com.neu.entities;

import java.net.InetAddress;
import java.net.UnknownHostException;

public class Client {

    static InetAddress ClientIP=null;

    //客户端默认发送端口
    static int gamePort=17770;
    static int wifiPort=17771;
    static int ltePort=17772;


    public static int getGamePort() {return gamePort;}

    public static void setGamePort(int gamePort) {Client.gamePort = gamePort;}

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
