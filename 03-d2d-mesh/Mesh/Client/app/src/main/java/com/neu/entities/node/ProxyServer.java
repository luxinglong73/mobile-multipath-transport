package com.neu.entities.node;

import java.net.InetSocketAddress;
import java.net.UnknownHostException;
import java.util.HashMap;
import java.util.LinkedHashMap;

/**
 * Proxy endpoint configuration.
 *
 * Configure your own server IP without modifying Java code by setting either:
 * - Gradle CLI property: ./gradlew assembleDebug -PproxyHost=YOUR_SERVER_IP
 * - local.properties:    proxy.host=YOUR_SERVER_IP
 */
public class ProxyServer {
    public static HashMap<String, String> serverMap = new LinkedHashMap<>();
    private static String serverName;

    static InetSocketAddress ProxyWifiAddr;
    static InetSocketAddress ProxyLteAddr;

    private static final int DEFAULT_WIFI_PORT = resolveBuildConfigInt("PROXY_WIFI_PORT", 18881);
    private static final int DEFAULT_LTE_PORT = resolveBuildConfigInt("PROXY_LTE_PORT", 18882);

    static {
        String configuredHost = System.getProperty("multipath.proxy.host");
        if (configuredHost == null || configuredHost.trim().isEmpty()) {
            configuredHost = resolveBuildConfigString("PROXY_HOST", "203.0.113.10");
        }
        String label = "1.DefaultProxy (" + configuredHost + ")";
        serverMap.put(label, configuredHost);
        setServer(label);
    }

    private static String resolveBuildConfigString(String fieldName, String fallback) {
        try {
            Class<?> cls = Class.forName("com.neu.acceleration.BuildConfig");
            Object val = cls.getField(fieldName).get(null);
            if (val instanceof String && !((String) val).trim().isEmpty()) {
                return ((String) val).trim();
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private static int resolveBuildConfigInt(String fieldName, int fallback) {
        try {
            Class<?> cls = Class.forName("com.neu.acceleration.BuildConfig");
            Object val = cls.getField(fieldName).get(null);
            if (val instanceof Integer) {
                return (Integer) val;
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    public static String getServerName() {
        return serverName;
    }

    public static void setServer(String name) {
        serverName = name;
        String host = serverMap.get(serverName);
        if (host != null) {
            ProxyWifiAddr = new InetSocketAddress(host, DEFAULT_WIFI_PORT);
            ProxyLteAddr = new InetSocketAddress(host, DEFAULT_LTE_PORT);
        }
    }

    public static void setCustomEndpoint(String label, String host, int wifiPort, int ltePort) {
        serverMap.put(label, host);
        serverName = label;
        ProxyWifiAddr = new InetSocketAddress(host, wifiPort);
        ProxyLteAddr = new InetSocketAddress(host, ltePort);
    }

    public static InetSocketAddress getProxyWifiAddr() {
        return ProxyWifiAddr;
    }

    public static InetSocketAddress getProxyLteAddr() {
        return ProxyLteAddr;
    }

    public ProxyServer() throws UnknownHostException {
    }
}
