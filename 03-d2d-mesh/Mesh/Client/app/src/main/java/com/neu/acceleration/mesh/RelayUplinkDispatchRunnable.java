package com.neu.acceleration.mesh;

import android.util.Log;

import com.neu.acceleration.d2d.RelaySessionRegistry;
import com.neu.entities.HonData;

import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;

public class RelayUplinkDispatchRunnable implements Runnable {
    private static final String TAG = "RelayUplinkDispatcher";
    private static final int FAIR_QUANTUM = 32;
    private static final int MAX_BATCH = 64;
    private static final long SESSION_STALE_MS = 6000;

    private final RelaySessionRegistry registry;
    private final LinkedBlockingQueue<HonData> lteQueue;

    public RelayUplinkDispatchRunnable(RelaySessionRegistry registry,
                                       LinkedBlockingQueue<HonData> lteQueue) {
        this.registry = registry;
        this.lteQueue = lteQueue;
    }

    @Override
    public void run() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                registry.awaitUplinkData(1000);
                registry.removeStale(SESSION_STALE_MS);
                List<RelaySessionRegistry.RoutedPacket> packets =
                        registry.drainUplinkFair(FAIR_QUANTUM, MAX_BATCH);
                for (RelaySessionRegistry.RoutedPacket routed : packets) {
                    lteQueue.put(routed.getPacket());
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (RuntimeException e) {
                Log.e(TAG, "Relay uplink dispatch failed", e);
            }
        }
    }
}
