package com.neu.entities.node;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.UnknownHostException;

public class Client {

    static InetSocketAddress ClientGameAddr = new InetSocketAddress(17770);
    static InetSocketAddress ClientWifiAddr = new InetSocketAddress(17771);
    static InetSocketAddress ClientLteAddr = new InetSocketAddress(17772);

    public static InetSocketAddress getClientGameAddr() {
        return ClientGameAddr;
    }

    public static InetSocketAddress getClientWifiAddr() {
        return ClientWifiAddr;
    }

    public static InetSocketAddress getClientLteAddr() {
        return ClientLteAddr;
    }
}
