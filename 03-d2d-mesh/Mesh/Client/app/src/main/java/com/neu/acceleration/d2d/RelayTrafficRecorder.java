package com.neu.acceleration.d2d;

import com.neu.entities.HonData;

public interface RelayTrafficRecorder {
    void record(RelayTrafficStats.Leg leg, HonData packet, int wireBytes, boolean accepted);
}
