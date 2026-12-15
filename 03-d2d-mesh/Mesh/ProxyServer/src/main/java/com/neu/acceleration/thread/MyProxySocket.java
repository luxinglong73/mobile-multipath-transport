package com.neu.acceleration.thread;

import com.neu.entities.node.ProxyServer;

import java.io.IOException;
import java.nio.channels.DatagramChannel;

public class MyProxySocket {

    static DatagramChannel lteChannel;
    static DatagramChannel wifiChannel;

    static {
        try {
            lteChannel = DatagramChannel.open();
            lteChannel.socket().bind(ProxyServer.getProxyLteAddr());
            lteChannel.configureBlocking(true);
            wifiChannel = DatagramChannel.open();
            wifiChannel.socket().bind(ProxyServer.getProxyWifiAddr());
            wifiChannel.configureBlocking(true);
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }


    DatagramChannel serverSocket=null;

    public static DatagramChannel getLteChannel() {
        return lteChannel;
    }

    public static void setLteChannel(DatagramChannel lteChannel) {
        MyProxySocket.lteChannel = lteChannel;
    }

    public static DatagramChannel getWifiChannel() {
        return wifiChannel;
    }

    public static void setWifiChannel(DatagramChannel wifiChannel) {
        MyProxySocket.wifiChannel = wifiChannel;
    }

    public DatagramChannel getServerSocket() {
        return serverSocket;
    }

    public void setServerSocket(DatagramChannel serverSocket) {
        this.serverSocket = serverSocket;
    }
}
