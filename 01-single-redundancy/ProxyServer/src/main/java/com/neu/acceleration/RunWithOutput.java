package com.neu.acceleration;

import com.neu.acceleration.debug.Output;

public class RunWithOutput {
    public static void main(String[] args) {
        Output.resetOutput(Output.mode1);
        Uplink.getInstance().run();
        Downlink.getInstance().run();
    }
}
