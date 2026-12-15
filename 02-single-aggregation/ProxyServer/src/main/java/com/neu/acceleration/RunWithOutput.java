package com.neu.acceleration;

import com.neu.acceleration.debug.Output;

public class RunWithOutput {
    public static void main(String[] args) {
        Output.resetOutput(Output.simple);
        System.out.println("Aggregate r2: 26-byte session, uplink single-path selection, LTE downlink, reorder budget 20ms");
        Uplink.getInstance().run();
        Downlink.getInstance().run();
    }
}
