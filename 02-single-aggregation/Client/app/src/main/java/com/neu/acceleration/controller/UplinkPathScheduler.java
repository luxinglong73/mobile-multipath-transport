package com.neu.acceleration.controller;

import com.neu.entities.HonHdr;


//当前手动设置了wifi和蜂窝比重 wifi:lte =2:1
public class UplinkPathScheduler {
    private long wifiSent;
    private long wifiAcked;
    private long lteSent;
    private long lteAcked;

    public synchronized byte selectPath(boolean wifiReady, boolean lteReady) {
        if (!wifiReady && !lteReady)
            return 0;
        if (!wifiReady)
            return reserve(HonHdr.PATH_LTE);
        if (!lteReady)
            return reserve(HonHdr.PATH_WIFI);

        long wifiInFlight = getWifiInFlight();
        long lteInFlight = getLteInFlight();
        if (wifiInFlight < lteInFlight)
            return reserve(HonHdr.PATH_WIFI);
        return reserve(HonHdr.PATH_LTE);
    }

    public synchronized void acknowledge(byte pathNum) {
        if (pathNum == HonHdr.PATH_WIFI) {
            if (wifiAcked < wifiSent)
                wifiAcked++;
        } else if (pathNum == HonHdr.PATH_LTE) {
            if (lteAcked < lteSent)
                lteAcked++;
        }
    }

    public synchronized void sendFailed(byte pathNum) {
        if (pathNum == HonHdr.PATH_WIFI) {
            if (wifiSent > wifiAcked)
                wifiSent--;
        } else if (pathNum == HonHdr.PATH_LTE) {
            if (lteSent > lteAcked)
                lteSent--;
        }
    }

    public synchronized void resetPath(byte pathNum) {
        if (pathNum == HonHdr.PATH_WIFI) {
            wifiSent = 0;
            wifiAcked = 0;
        } else if (pathNum == HonHdr.PATH_LTE) {
            lteSent = 0;
            lteAcked = 0;
        }
    }

    public synchronized void reset() {
        wifiSent = 0;
        wifiAcked = 0;
        lteSent = 0;
        lteAcked = 0;
    }

    public synchronized void reservePath(byte pathNum) {
        reserve(pathNum);
    }

    public synchronized long getWifiInFlight() {
        return Math.max(0, wifiSent - wifiAcked);
    }

    public synchronized long getLteInFlight() {
        return Math.max(0, lteSent - lteAcked);
    }

    private byte reserve(byte pathNum) {
        if (pathNum == HonHdr.PATH_WIFI)
            wifiSent++;
        else
            lteSent++;
        return pathNum;
    }
}
