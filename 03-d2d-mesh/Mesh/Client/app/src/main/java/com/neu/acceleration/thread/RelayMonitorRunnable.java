package com.neu.acceleration.thread;

import com.neu.acceleration.d2d.D2dSessionController;
import com.neu.acceleration.d2d.RelaySessionRegistry;
import com.neu.acceleration.d2d.RelayTrafficFormatter;
import com.neu.acceleration.d2d.RelayTrafficStats;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.components.TrafficLineChart;

import java.util.ArrayList;
import java.util.List;

public final class RelayMonitorRunnable implements Runnable {
    private static final long UPDATE_INTERVAL_MS = 1_000L;
    private static final long ACTIVE_TIMEOUT_MS = 2_000L;

    private final ChartActivity activity;
    private volatile boolean running = true;

    public RelayMonitorRunnable(ChartActivity activity) {
        this.activity = activity;
    }

    @Override
    public void run() {
        RelayTrafficStats stats = RelayTrafficStats.shared();
        RelayTrafficStats.Snapshot previous = stats.snapshot();
        while (running && !Thread.currentThread().isInterrupted()) {
            RelayTrafficStats.Snapshot current = stats.snapshot();
            double uplinkRate = current.bytesPerSecondSince(
                    previous, RelayTrafficStats.Leg.LTE_UPLINK_SENT);
            double downlinkRate = current.bytesPerSecondSince(
                    previous, RelayTrafficStats.Leg.D2D_DOWNLINK_SENT);
            List<RelaySessionRegistry.RelaySession> sessions =
                    RelaySessionRegistry.shared().getSessionsSnapshot();
            List<Integer> onlineConnSeqs = new ArrayList<>(sessions.size());
            for (RelaySessionRegistry.RelaySession session : sessions) {
                onlineConnSeqs.add(session.getConnSeq());
            }
            int expectedPeers = D2dSessionController.getInstance().getExpectedPeerCount();

            ChartActivity.sendMsg(4, current.isActive(ACTIVE_TIMEOUT_MS)
                    ? "D2D 中继活跃" : "等待业务流量");
            ChartActivity.sendMsg(13, RelayTrafficFormatter.format(
                    current, onlineConnSeqs, expectedPeers, uplinkRate, downlinkRate));

            final float uplinkPoint = (float) uplinkRate;
            final float downlinkPoint = (float) downlinkRate;
            activity.runOnUiThread(() ->
                    TrafficLineChart.paintRelay(uplinkPoint, downlinkPoint));
            previous = current;

            try {
                Thread.sleep(UPDATE_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
    }

    public void stop() {
        running = false;
    }
}
