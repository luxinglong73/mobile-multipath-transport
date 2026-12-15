package com.neu.entities.node;

import com.neu.tun.TunDevice;

import java.net.InetSocketAddress;
import java.net.UnknownHostException;

public class ProxyServer {
    static InetSocketAddress ProxyWifiAddr = new InetSocketAddress(Integer.getInteger("proxy.wifi.port", 18881));
    static InetSocketAddress ProxyLteAddr = new InetSocketAddress(Integer.getInteger("proxy.lte.port", 18882));
    static InetSocketAddress ProxyIdleAddr1 = new InetSocketAddress(Integer.getInteger("proxy.idle.port", 18883));

    static boolean listenerMode = true;

    static TunDevice tun = new TunDevice(System.getProperty("tun.device", "tun0"));

    public static InetSocketAddress getProxyWifiAddr() {
        return ProxyWifiAddr;
    }

    public static InetSocketAddress getProxyLteAddr() {
        return ProxyLteAddr;
    }

    public static InetSocketAddress getProxyIdleAddr1() {
        return ProxyIdleAddr1;
    }

    public static boolean isListenerMode() {
        return listenerMode;
    }

    public static void setListenerMode(boolean listenerMode) {
        ProxyServer.listenerMode = listenerMode;
    }

    public static TunDevice getTun() {
        return tun;
    }

    public ProxyServer() throws UnknownHostException {
    }
}
