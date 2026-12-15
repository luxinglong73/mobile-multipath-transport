package com.neu.entities.node;

import java.net.InetSocketAddress;
import java.net.UnknownHostException;

public class Server {
    static InetSocketAddress ProxyUDPAddr = new InetSocketAddress(Integer.getInteger("echo.udp.port", 18883));
    static InetSocketAddress ProxyTCPAddr = new InetSocketAddress(Integer.getInteger("echo.tcp.port", 18884));

    public static InetSocketAddress getProxyUDPAddr() {
        return ProxyUDPAddr;
    }

    public static InetSocketAddress getProxyTCPAddr() {
        return ProxyTCPAddr;
    }

    public Server() throws UnknownHostException {
    }
}
