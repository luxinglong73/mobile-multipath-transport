package com.neu.entities;

import com.neu.acceleration.controller.NetworkManager;
import com.neu.acceleration.controller.Uplink;
import com.neu.entities.node.Client;

import java.io.IOException;
import java.nio.channels.DatagramChannel;

public class MyClientSocket {

    static DatagramChannel lteChannel=null;
    static DatagramChannel wifiChannel=null;
    static public volatile boolean isLteReady=false;
    static public volatile boolean isWifiReady=false;

    public static synchronized DatagramChannel getLteChannel() {
        try {
            if (lteChannel==null || !lteChannel.isOpen()){
                setReady(HonHdr.PATH_LTE, false);
                lteChannel = DatagramChannel.open();
                lteChannel.socket().bind(Client.getClientLteAddr());
            }
            if (!isLteReady)
                NetworkManager.bindLTENetwork(lteChannel.socket());
            return lteChannel;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
    public static synchronized DatagramChannel getWifiChannel() {
        try {
            if (wifiChannel==null || !wifiChannel.isOpen()){
                setReady(HonHdr.PATH_WIFI, false);
                wifiChannel = DatagramChannel.open();
                wifiChannel.socket().bind(Client.getClientWifiAddr());
            }
            if (!isWifiReady)
                NetworkManager.bindWifiNetwork(wifiChannel.socket());
            return wifiChannel;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public static synchronized void updateLTE() {
        NetworkManager.bindLTENetwork(lteChannel.socket()); //将socket绑定到蜂窝网络上
    }

    public static boolean isReady(byte path) {
        return path == HonHdr.PATH_WIFI ? isWifiReady : isLteReady;
    }

    public static void setReady(byte path, boolean ready) {
        Object lock = path == HonHdr.PATH_WIFI
                ? LinkMsg.getInstance().getWifiLock() : LinkMsg.getInstance().getLteLock();
        synchronized (lock) {
            if (path == HonHdr.PATH_WIFI)
                isWifiReady = ready;
            else
                isLteReady = ready;
            if (!ready)
                Uplink.getInstance().discardQueuedPackets(path);
            lock.notifyAll();
        }
    }

}
