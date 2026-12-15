package com.neu.entities;

import java.net.InetSocketAddress;
import java.net.UnknownHostException;

/**
 * Target echo server configuration for TestGame tunnel latency breakdown probes.
 * Configure via -PechoHost=YOUR_ECHO_SERVER_IP or edit DEFAULT_PROXY_HOST / DEFAULT_ECHO_HOST.
 */
public class Server {

    static String DEFAULT_PROXY_HOST = "203.0.113.10";
    static String DEFAULT_ECHO_HOST = com.neu.testgame.BuildConfig.ECHO_HOST;

    static InetSocketAddress ProxyWifiAddr = new InetSocketAddress(DEFAULT_PROXY_HOST, 18881);
    static InetSocketAddress ProxyLteAddr = new InetSocketAddress(DEFAULT_PROXY_HOST, 18882);
    static InetSocketAddress ProxyUDPAddr = new InetSocketAddress(DEFAULT_ECHO_HOST, 18883);
    static InetSocketAddress ProxyTCPAddr = new InetSocketAddress(DEFAULT_ECHO_HOST, 18884);

    public static InetSocketAddress getProxyWifiAddr() {
        return ProxyWifiAddr;
    }

    public static InetSocketAddress getProxyLteAddr() {
        return ProxyLteAddr;
    }

    public static InetSocketAddress getProxyUDPAddr() {
        return ProxyUDPAddr;
    }

    public static InetSocketAddress getProxyTCPAddr() {
        return ProxyTCPAddr;
    }

    public Server() throws UnknownHostException {
    }
}
