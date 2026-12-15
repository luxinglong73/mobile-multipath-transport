package com.neu.acceleration.d2d;

import com.neu.entities.HonHdr;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

public class D2dLaneRegistryTest {
    @Test
    public void assignsTwoNeighborsToStableLanes() {
        D2dLaneRegistry registry = new D2dLaneRegistry();

        registry.updateDirectNeighbors(Collections.singletonList(200));
        registry.updateDirectNeighbors(Arrays.asList(100, 200));

        assertEquals(Integer.valueOf(200), registry.getNeighbor(HonHdr.PATH_D2D_1));
        assertEquals(Integer.valueOf(100), registry.getNeighbor(HonHdr.PATH_D2D_2));
        assertEquals(0x03, registry.getActiveMask());
    }

    @Test
    public void losingFirstLaneDoesNotRenumberSecondLane() {
        D2dLaneRegistry registry = new D2dLaneRegistry();
        registry.updateDirectNeighbors(Arrays.asList(100, 200));

        registry.updateDirectNeighbors(Collections.singletonList(200));

        assertNull(registry.getNeighbor(HonHdr.PATH_D2D_1));
        assertEquals(Integer.valueOf(200), registry.getNeighbor(HonHdr.PATH_D2D_2));
        assertEquals(0x02, registry.getActiveMask());

        registry.updateDirectNeighbors(Arrays.asList(200, 300));
        assertEquals(Integer.valueOf(300), registry.getNeighbor(HonHdr.PATH_D2D_1));
        assertEquals(Integer.valueOf(200), registry.getNeighbor(HonHdr.PATH_D2D_2));
    }

    @Test
    public void ignoresExtraNeighborsBeyondTwo() {
        D2dLaneRegistry registry = new D2dLaneRegistry();
        registry.updateDirectNeighbors(Arrays.asList(10, 20, 30));

        assertEquals(2, registry.getActiveCount());
        assertEquals(Integer.valueOf(10), registry.getNeighbor(HonHdr.PATH_D2D_1));
        assertEquals(Integer.valueOf(20), registry.getNeighbor(HonHdr.PATH_D2D_2));
    }
}
