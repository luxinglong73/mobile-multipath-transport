package com.neu.entities;

import com.neu.acceleration.controller.NetworkManager;
import com.neu.entities.node.Client;

import java.io.IOException;
import java.nio.channels.DatagramChannel;

public class MyClientSocket {

    static DatagramChannel lteChannel=null;
    static DatagramChannel wifiChannel=null;
    static public boolean isLteReady=false;
    static public boolean isWifiReady=false;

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

    public static synchronized void updateLTE() {
        NetworkManager.bindLTENetwork(lteChannel.socket()); //将socket绑定到蜂窝网络上
    }

}
