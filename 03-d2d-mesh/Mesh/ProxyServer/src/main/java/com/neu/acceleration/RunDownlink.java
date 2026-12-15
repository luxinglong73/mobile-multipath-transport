package com.neu.acceleration;

public class RunDownlink {

    public static void main(String[] args) {
        Uplink.getInstance().run();
        Downlink.getInstance().run();
    }
}
