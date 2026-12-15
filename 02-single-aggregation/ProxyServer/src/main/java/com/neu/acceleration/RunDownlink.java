package com.neu.acceleration;

public class RunDownlink {

    public static void main(String[] args) {
        System.out.println("Aggregate r2: 26-byte session, uplink single-path selection, LTE downlink, reorder budget 20ms");
        Uplink.getInstance().run();
        Downlink.getInstance().run();
    }
}
