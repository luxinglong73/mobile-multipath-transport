package com.neu.entities.node;

import java.net.InetSocketAddress;
import java.net.UnknownHostException;

public class ProxyServer {
    static String DEFAULT_HOST = System.getProperty("proxy.host", "203.0.113.10");

    static InetSocketAddress ProxyWifiAddr = new InetSocketAddress(DEFAULT_HOST, Integer.getInteger("proxy.wifi.port", 18881));
    static InetSocketAddress ProxyLteAddr = new InetSocketAddress(DEFAULT_HOST, Integer.getInteger("proxy.lte.port", 18882));

    public static InetSocketAddress getProxyWifiAddr() {
        return ProxyWifiAddr;
    }

    public static InetSocketAddress getProxyLteAddr() {
        return ProxyLteAddr;
    }

    public ProxyServer() throws UnknownHostException {
    }
}
