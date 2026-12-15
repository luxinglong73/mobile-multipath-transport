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

    public static void setReady(byte path, boolean ready) {
        boolean wifi = path == HonHdr.PATH_WIFI;
        LinkMsg msg = LinkMsg.getInstance();
        Object lock = wifi ? msg.getWifiLock() : msg.getLteLock();
        synchronized (lock) {
            if (wifi) isWifiReady = ready;
            else isLteReady = ready;
            if (!ready) {
                if (wifi) Uplink.getInstance().wifiQueue.clear();
                else Uplink.getInstance().lteQueue.clear();
            }
            lock.notifyAll();
        }
    }

    public static synchronized DatagramChannel getLteChannel() {
        try {
            if (lteChannel==null || !lteChannel.isOpen()){
                lteChannel = DatagramChannel.open();
                lteChannel.socket().bind(Client.getClientLteAddr());
                NetworkManager.bindLTENetwork(lteChannel.socket());
            }
            return lteChannel;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }
    public static synchronized DatagramChannel getWifiChannel() {
        try {
            if (wifiChannel==null || !wifiChannel.isOpen()){
                wifiChannel = DatagramChannel.open();
                wifiChannel.socket().bind(Client.getClientWifiAddr());
                NetworkManager.bindWifiNetwork(wifiChannel.socket());
            }
            return wifiChannel;
        } catch (IOException e) {
            throw new RuntimeException(e);
        }
    }

    public static synchronized void closeChannels() {
        setReady(HonHdr.PATH_WIFI, false);
        setReady(HonHdr.PATH_LTE, false);
        try { if (wifiChannel != null) wifiChannel.close(); } catch (IOException e) { e.printStackTrace(); }
        try { if (lteChannel != null) lteChannel.close(); } catch (IOException e) { e.printStackTrace(); }
        wifiChannel = null;
        lteChannel = null;
    }

    public static synchronized void updateLTE() {
        NetworkManager.bindLTENetwork(lteChannel.socket()); //将socket绑定到蜂窝网络上
    }

}
