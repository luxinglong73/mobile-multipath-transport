package com.neu.acceleration.mesh;

import android.util.Log;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.acceleration.d2d.D2dLaneRegistry;
import com.neu.acceleration.d2d.D2dSessionController;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;
import com.ustadmobile.mesh.vnet.LocalNodeState;
import kotlinx.coroutines.flow.Flow;
import kotlinx.coroutines.flow.StateFlow;

import com.neu.entities.HonHdr;

import java.util.ArrayList;
import java.util.List;

/**
 * Mesh缃戠粶閭诲眳鍙戠幇缁勪欢
 * 璐熻矗鍙戠幇鍜岀鐞嗛偦灞呰妭鐐?
 */
public class MeshNeighborDiscovery {

    private static final String TAG = "MeshNeighborDiscovery";
    private static final int MAX_NEIGHBOR_WAIT_SECONDS = 15;

    private final AndroidVirtualNode virtualNode;
    private final D2dLaneRegistry laneRegistry;

    public MeshNeighborDiscovery(AndroidVirtualNode virtualNode) {
        this(virtualNode, new D2dLaneRegistry());
    }

    public MeshNeighborDiscovery(AndroidVirtualNode virtualNode, D2dLaneRegistry laneRegistry) {
        this.virtualNode = virtualNode;
        this.laneRegistry = laneRegistry;
    }

    /**
     * 绛夊緟鍙戠幇閭诲眳鑺傜偣
     *
     * @return 閭诲眳铏氭嫙鍦板潃锛屽鏋滆秴鏃惰繑鍥瀗ull
     */
    public Integer waitForNeighbor() {
        return waitForNeighbor(HonHdr.PATH_D2D_1);
    }

    public Integer waitForNeighbor(byte d2dPath) {
        Integer cached = getNeighborForPath(d2dPath);
        if (cached != null) {
            return cached;
        }

        Log.i(TAG, "绛夊緟鍙戠幇閭诲眳鑺傜偣...");

        for (int attempt = 0; attempt < MAX_NEIGHBOR_WAIT_SECONDS; attempt++) {
            try {
                refreshNeighbors();
                Integer target = getNeighborForPath(d2dPath);
                if (target != null) {
                    Log.i(TAG, "鍙戠幇閭诲眳鑺傜偣锛宲ath=" + HonHdr.getPathName(d2dPath) + ", 鍦板潃=" + target);
                    return target;
                }
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Log.w(TAG, "Neighbor discovery interrupted");
                Thread.currentThread().interrupt();
                return null;
            }
        }

        Log.e(TAG, "閭诲眳鍙戠幇瓒呮椂");
        return null;
    }

    private synchronized void refreshNeighbors() {
        Flow<LocalNodeState> stateFlow = virtualNode.getState();
        if (!(stateFlow instanceof StateFlow)) {
            return;
        }
        LocalNodeState state = ((StateFlow<LocalNodeState>) stateFlow).getValue();
        if (state == null || state.getOriginatorMessages().isEmpty()) {
            return;
        }

        List<Integer> directNeighbors = new ArrayList<>();
        for (java.util.Map.Entry<Integer, com.ustadmobile.mesh.vnet.VirtualNode.LastOriginatorMessage>
                entry : state.getOriginatorMessages().entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null
                    && entry.getValue().getHopCount() == (byte) 1) {
                directNeighbors.add(entry.getKey());
            }
        }
        laneRegistry.updateDirectNeighbors(directNeighbors);
        UplinkScheduler scheduler = UplinkScheduler.getInstance();
        scheduler.setLaneAvailable(HonHdr.PATH_D2D_1,
                laneRegistry.getNeighbor(HonHdr.PATH_D2D_1) != null);
        scheduler.setLaneAvailable(HonHdr.PATH_D2D_2,
                laneRegistry.getNeighbor(HonHdr.PATH_D2D_2) != null);
        D2dSessionController.getInstance().onD2dMaskChanged(laneRegistry.getActiveMask());
    }

    public Integer getNeighborForPath(byte d2dPath) {
        return laneRegistry.getNeighbor(d2dPath);
    }

    /**
     * 鑾峰彇褰撳墠宸插彂鐜扮殑閭诲眳鍦板潃
     *
     * @return 閭诲眳鍦板潃锛屽鏋滄湭鍙戠幇杩斿洖null
     */
    public Integer getCurrentNeighbor() {
        return getCurrentNeighbor(HonHdr.PATH_D2D_1);
    }

    public Integer getCurrentNeighbor(byte d2dPath) {
        Integer target = getNeighborForPath(d2dPath);
        if (target != null) {
            return target;
        }
        refreshNeighbors();
        return getNeighborForPath(d2dPath);
    }

    /**
     * 閲嶇疆閭诲眳鍙戠幇鐘舵€?
     */
    public void reset() {
        laneRegistry.reset();
        UplinkScheduler.getInstance().setLaneAvailable(HonHdr.PATH_D2D_1, false);
        UplinkScheduler.getInstance().setLaneAvailable(HonHdr.PATH_D2D_2, false);
        D2dSessionController.getInstance().onD2dMaskChanged(0);
        Log.i(TAG, "閭诲眳鍙戠幇鐘舵€佸凡閲嶇疆");
    }

    public D2dLaneRegistry getLaneRegistry() {
        return laneRegistry;
    }
}
