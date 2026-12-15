package com.neu.acceleration.d2d;

import com.neu.entities.HonHdr;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class D2dLaneRegistry {
    private Integer lane1Neighbor;
    private Integer lane2Neighbor;

    public synchronized void updateDirectNeighbors(Collection<Integer> neighbors) {
        Set<Integer> active = new HashSet<>();
        if (neighbors != null) {
            for (Integer neighbor : neighbors) {
                if (neighbor != null) {
                    active.add(neighbor);
                }
            }
        }

        if (lane1Neighbor != null && !active.contains(lane1Neighbor)) {
            lane1Neighbor = null;
        }
        if (lane2Neighbor != null && !active.contains(lane2Neighbor)) {
            lane2Neighbor = null;
        }

        List<Integer> unassigned = new ArrayList<>(active);
        unassigned.remove(lane1Neighbor);
        unassigned.remove(lane2Neighbor);
        Collections.sort(unassigned);
        for (Integer neighbor : unassigned) {
            if (lane1Neighbor == null) {
                lane1Neighbor = neighbor;
            } else if (lane2Neighbor == null) {
                lane2Neighbor = neighbor;
            } else {
                break;
            }
        }
    }

    public synchronized Integer getNeighbor(byte path) {
        return path == HonHdr.PATH_D2D_2 ? lane2Neighbor : lane1Neighbor;
    }

    public synchronized int getActiveMask() {
        int mask = 0;
        if (lane1Neighbor != null) {
            mask |= 0x01;
        }
        if (lane2Neighbor != null) {
            mask |= 0x02;
        }
        return mask;
    }

    public synchronized int getActiveCount() {
        return Integer.bitCount(getActiveMask());
    }

    public synchronized void reset() {
        lane1Neighbor = null;
        lane2Neighbor = null;
    }
}
