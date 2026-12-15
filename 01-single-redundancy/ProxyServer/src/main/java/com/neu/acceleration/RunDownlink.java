package com.neu.acceleration;

public class RunDownlink {

    public static void main(String[] args) {
        if (args.length != 0) throw new IllegalArgumentException("R2 uses full redundancy; no scheduler arguments.");
        System.out.println("Proxy r2p1: protocol=26, downlink=redundant, uplink=shared-dedup, MTU=1320 (checked by launcher)");
        Uplink.getInstance().run();
        Downlink.getInstance().run();
    }
}
