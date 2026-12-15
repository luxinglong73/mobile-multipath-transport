package com.neu.entities;

import java.util.Arrays;

/** Bounded duplicate suppression; accepts reordering without waiting for missing packets. */
public final class ReceiveWindow {
    private static final int SIZE = 65536;
    private final int[] tags = new int[SIZE];
    private final boolean[] used = new boolean[SIZE];
    private int highest;
    private boolean initialized;

    public synchronized boolean duplicate(int seq) {
        if (!initialized) { highest = seq; initialized = true; }
        int delta = seq - highest;
        if (delta > 0) {
            if (delta >= SIZE) Arrays.fill(used, false);
            else for (int i = 1; i <= delta; i++) used[(highest + i) & (SIZE - 1)] = false;
            highest = seq;
        } else if (Integer.toUnsignedLong(highest - seq) >= SIZE) {
            return true;
        }
        int slot = seq & (SIZE - 1);
        if (used[slot] && tags[slot] == seq) return true;
        used[slot] = true;
        tags[slot] = seq;
        return false;
    }
    public synchronized boolean contains(int seq) {
        if (!initialized || Integer.toUnsignedLong(highest - seq) >= SIZE) return false;
        int slot=seq & (SIZE - 1);
        return used[slot] && tags[slot] == seq;
    }
    public synchronized void clear() { Arrays.fill(used, false); initialized = false; }
}
