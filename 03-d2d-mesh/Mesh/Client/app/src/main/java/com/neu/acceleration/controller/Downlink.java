package com.neu.acceleration.controller;

import android.util.Log;
import com.neu.acceleration.thread.DownlinkRecvRunnable;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.LinkMsg;

import java.net.SocketException;
import java.net.UnknownHostException;
import java.util.concurrent.LinkedBlockingDeque;

public class Downlink {
    public static Downlink instance = null;

    public LinkedBlockingDeque<HonData> queue = new LinkedBlockingDeque<>();
    public LinkedBlockingDeque<HonData> d2dQueue = new LinkedBlockingDeque<>();

    private volatile boolean isAuxiliaryDevice = false;
    private volatile boolean relayOnly = false;

    private Thread RecvWiFiThread = null;
    private Thread RecvLTEThread = null;
    LinkMsg linkMsg = LinkMsg.getInstance();

    public static Downlink getInstance() {
        if (instance == null) {
            synchronized (Downlink.class) {
                if (instance == null) {
                    instance = new Downlink();
                }
            }
        }
        return instance;
    }

    public void setAuxiliaryDevice(boolean isAuxiliary) {
        this.isAuxiliaryDevice = isAuxiliary;
        Log.i("Downlink", "Auxiliary device mode=" + isAuxiliary);
    }

    public boolean isAuxiliaryDevice() {
        return isAuxiliaryDevice;
    }

    public void setRelayOnly(boolean relayOnly) {
        this.relayOnly = relayOnly;
        if (relayOnly) {
            isAuxiliaryDevice = true;
        }
        Log.i("Downlink", "Relay-only mode=" + relayOnly);
    }

    public boolean isRelayOnly() {
        return relayOnly;
    }

    public void runWifi() throws UnknownHostException, SocketException, InterruptedException {
        if (RecvWiFiThread == null || RecvWiFiThread.isInterrupted() || !RecvWiFiThread.isAlive()) {
            RecvWiFiThread = new Thread(new DownlinkRecvRunnable(HonHdr.PATH_WIFI, queue, linkMsg.getWifiLock()));
        }
        if (!RecvWiFiThread.isAlive()) {
            RecvWiFiThread.start();
        }
    }

    public void stopWifi() throws UnknownHostException, SocketException, InterruptedException {
        if (RecvWiFiThread != null && !RecvWiFiThread.isInterrupted()) {
            RecvWiFiThread.interrupt();
        }
    }

    public void runLte() throws UnknownHostException, SocketException, InterruptedException {
        if (RecvLTEThread == null || RecvLTEThread.isInterrupted() || !RecvLTEThread.isAlive()) {
            RecvLTEThread = new Thread(new DownlinkRecvRunnable(HonHdr.PATH_LTE, queue, linkMsg.getLteLock()));
        }
        if (!RecvLTEThread.isAlive()) {
            RecvLTEThread.start();
        }
    }

    public void stopLte() throws UnknownHostException, SocketException, InterruptedException {
        if (RecvLTEThread != null && !RecvLTEThread.isInterrupted()) {
            RecvLTEThread.interrupt();
        }
    }

    public void stop() {
        if (RecvWiFiThread != null) {
            RecvWiFiThread.interrupt();
        }
        if (RecvLTEThread != null) {
            RecvLTEThread.interrupt();
        }
    }
}
