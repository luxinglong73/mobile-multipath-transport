package com.neu.entities.node;

import java.net.InetAddress;
import java.net.UnknownHostException;

public class Server {
    static InetAddress ServerIP;

    //代理服务器默认接收IP地址
    static {
        try {
            ServerIP = InetAddress.getByName(System.getProperty("server.wifi.host", "127.0.0.1"));
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
    }

    //代理服务器默认接收端口
    static int ServerPort = 18881;


    public static InetAddress getServerIP() {
        return ServerIP;
    }

    public static int getServerPort() {
        return ServerPort;
    }

    public Server() throws UnknownHostException {
    }
}
