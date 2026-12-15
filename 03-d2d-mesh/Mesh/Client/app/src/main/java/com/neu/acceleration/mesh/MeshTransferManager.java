package com.neu.acceleration.mesh;

import android.util.Log;

import com.neu.acceleration.controller.WifiDirectHotspotManager;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.d2d.RelaySessionRegistry;
import com.neu.acceleration.d2d.D2dTrafficRole;
import com.neu.entities.HonHdr;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;

/**
 * Owns the Mesh transport threads for the D2D data plane.
 */
public class MeshTransferManager {

    private static final String TAG = "MeshTransferManager";

    private final WifiDirectHotspotManager wifiDirectManager;
    private final AndroidVirtualNode virtualNode;
    private final D2dTrafficRole role;
    private final int maxPeers;
    private final Object networkLock = new Object();

    private Thread uplinkSendThread;
    private Thread uplinkSendThread2;
    private Thread uplinkRecvThread;
    private Thread relayUplinkDispatchThread;
    private Thread downlinkSendThread;
    private Thread downlinkRecvThread;

    private MeshUplinkSendRunnable uplinkSendRunnable;
    private MeshUplinkSendRunnable uplinkSendRunnable2;
    private MeshUplinkRecvRunnable uplinkRecvRunnable;
    private RelayUplinkDispatchRunnable relayUplinkDispatchRunnable;
    private MeshRelayDownlinkSendRunnable downlinkSendRunnable;
    private MeshDownlinkRecvRunnable downlinkRecvRunnable;

    private MeshNeighborDiscovery neighborDiscovery;
    private final RelaySessionRegistry relaySessionRegistry;

    private volatile boolean isRunning = false;

    public MeshTransferManager(WifiDirectHotspotManager hotspotMgr, boolean isSender) {
        this(hotspotMgr, isSender ? D2dTrafficRole.BENEFICIARY
                : D2dTrafficRole.RELAY_PROVIDER, isSender ? 2 : 2);
    }

    public MeshTransferManager(WifiDirectHotspotManager hotspotMgr,
                               D2dTrafficRole role, int maxPeers) {
        if (role == null || maxPeers < 1 || maxPeers > 2) {
            throw new IllegalArgumentException("D2D role and one or two peers are required");
        }
        this.wifiDirectManager = hotspotMgr;
        this.role = role;
        this.maxPeers = maxPeers;
        this.virtualNode = hotspotMgr.getVirtualNode();
        this.relaySessionRegistry = RelaySessionRegistry.shared();

        if (virtualNode == null) {
            throw new IllegalStateException("VirtualNode is not ready; cannot create MeshTransferManager");
        }
    }

    public static MeshTransferManager startBeneficiary(WifiDirectHotspotManager hotspotMgr,
                                                        int maxHelpers) {
        MeshTransferManager manager = new MeshTransferManager(
                hotspotMgr, D2dTrafficRole.BENEFICIARY, maxHelpers);
        manager.start();
        return manager;
    }

    public static MeshTransferManager startRelayProvider(WifiDirectHotspotManager hotspotMgr,
                                                          int maxClients) {
        MeshTransferManager manager = new MeshTransferManager(
                hotspotMgr, D2dTrafficRole.RELAY_PROVIDER, maxClients);
        manager.start();
        return manager;
    }

    public synchronized void start() {
        if (isRunning) {
            Log.w(TAG, "MeshTransferManager is already running");
            return;
        }

        try {
            Log.i(TAG, "Starting MeshTransferManager, role=" + role + ", maxPeers=" + maxPeers);

            neighborDiscovery = new MeshNeighborDiscovery(virtualNode);
            if (role == D2dTrafficRole.BENEFICIARY) {
                startSenderThreads();
            } else {
                startReceiverThreads();
            }
            startCommonThreads();

            isRunning = true;
            Log.i(TAG, "MeshTransferManager started");
        } catch (Exception e) {
            Log.e(TAG, "Failed to start MeshTransferManager", e);
            cleanup();
            throw new RuntimeException("Failed to start MeshTransferManager", e);
        }
    }

    private void startSenderThreads() {
        Log.i(TAG, "Starting sender thread group");

        uplinkSendRunnable = new MeshUplinkSendRunnable(
                virtualNode, neighborDiscovery, networkLock, HonHdr.PATH_D2D_1);
        uplinkSendThread = new Thread(uplinkSendRunnable, "mesh-uplink-send-d2d1");
        uplinkSendThread.start();

        if (maxPeers > 1) {
            uplinkSendRunnable2 = new MeshUplinkSendRunnable(
                    virtualNode, neighborDiscovery, networkLock, HonHdr.PATH_D2D_2);
            uplinkSendThread2 = new Thread(uplinkSendRunnable2, "mesh-uplink-send-d2d2");
            uplinkSendThread2.start();
        }

        downlinkRecvRunnable = new MeshDownlinkRecvRunnable(virtualNode);
        downlinkRecvThread = new Thread(downlinkRecvRunnable, "mesh-downlink-recv");
        downlinkRecvThread.start();

        Log.i(TAG, "Sender thread group started");
    }

    private void startReceiverThreads() {
        Log.i(TAG, "Starting receiver thread group");

        uplinkRecvRunnable = new MeshUplinkRecvRunnable(virtualNode, relaySessionRegistry);
        uplinkRecvThread = new Thread(uplinkRecvRunnable, "mesh-uplink-recv");
        uplinkRecvThread.start();

        relayUplinkDispatchRunnable = new RelayUplinkDispatchRunnable(
                relaySessionRegistry, Uplink.getInstance().lteQueue);
        relayUplinkDispatchThread = new Thread(relayUplinkDispatchRunnable,
                "relay-uplink-dispatch");
        relayUplinkDispatchThread.start();

        downlinkSendRunnable = new MeshRelayDownlinkSendRunnable(virtualNode, relaySessionRegistry);
        downlinkSendThread = new Thread(downlinkSendRunnable, "mesh-relay-downlink-send");
        downlinkSendThread.start();

        Log.i(TAG, "Receiver thread group started");
    }

    private void startCommonThreads() {
        // No shared transport threads are needed yet.
    }

    public synchronized void stop() {
        if (!isRunning) {
            Log.w(TAG, "MeshTransferManager is not running");
            return;
        }

        Log.i(TAG, "Stopping MeshTransferManager");
        isRunning = false;
        stopAllThreads();
        cleanup();
        Log.i(TAG, "MeshTransferManager stopped");
    }

    private void stopAllThreads() {
        if (uplinkRecvRunnable != null) {
            uplinkRecvRunnable.stop();
        }
        if (downlinkRecvRunnable != null) {
            downlinkRecvRunnable.stop();
        }
        if (downlinkSendRunnable != null) {
            downlinkSendRunnable.stop();
        }

        interruptAndJoinThread(uplinkSendThread, "uplink-send-d2d1");
        interruptAndJoinThread(uplinkSendThread2, "uplink-send-d2d2");
        interruptAndJoinThread(uplinkRecvThread, "uplink-recv");
        interruptAndJoinThread(relayUplinkDispatchThread, "relay-uplink-dispatch");
        interruptAndJoinThread(downlinkSendThread, "downlink-send");
        interruptAndJoinThread(downlinkRecvThread, "downlink-recv");
    }

    private void interruptAndJoinThread(Thread thread, String threadName) {
        if (thread == null || !thread.isAlive()) {
            return;
        }

        Log.i(TAG, "Stopping " + threadName + " thread");
        thread.interrupt();
        try {
            thread.join(3000);
            if (thread.isAlive()) {
                Log.w(TAG, threadName + " thread did not stop within 3 seconds");
            } else {
                Log.i(TAG, threadName + " thread stopped");
            }
        } catch (InterruptedException e) {
            Log.w(TAG, "Interrupted while waiting for " + threadName + " thread");
            Thread.currentThread().interrupt();
        }
    }

    private void cleanup() {
        uplinkSendThread = null;
        uplinkSendThread2 = null;
        uplinkRecvThread = null;
        relayUplinkDispatchThread = null;
        downlinkSendThread = null;
        downlinkRecvThread = null;

        uplinkSendRunnable = null;
        uplinkSendRunnable2 = null;
        uplinkRecvRunnable = null;
        relayUplinkDispatchRunnable = null;
        downlinkSendRunnable = null;
        downlinkRecvRunnable = null;

        neighborDiscovery = null;
    }

    public boolean isRunning() {
        return isRunning;
    }

    public String getStatistics() {
        if (!isRunning) {
            return "MeshTransferManager is not running";
        }

        StringBuilder stats = new StringBuilder();
        stats.append("Mesh transport statistics:\n");
        stats.append("role: ").append(role).append("\n");

        if (role == D2dTrafficRole.BENEFICIARY) {
            if (uplinkSendRunnable != null) {
                stats.append("uplink d2d1: ").append(uplinkSendRunnable.getSentPackets()).append(" packets\n");
            }
            if (uplinkSendRunnable2 != null) {
                stats.append("uplink d2d2: ").append(uplinkSendRunnable2.getSentPackets()).append(" packets\n");
            }
            if (downlinkRecvRunnable != null) {
                stats.append("downlink recv: ").append(downlinkRecvRunnable.getReceivedPackets()).append(" packets\n");
            }
        } else {
            if (uplinkRecvRunnable != null) {
                stats.append("uplink recv: ").append(uplinkRecvRunnable.getReceivedPackets()).append(" packets\n");
            }
            if (downlinkSendRunnable != null) {
                stats.append("downlink send: ").append(downlinkSendRunnable.getSentPackets()).append(" packets\n");
            }
        }

        return stats.toString();
    }

    public void notifyNetworkReady() {
        synchronized (networkLock) {
            networkLock.notifyAll();
        }
    }
}
