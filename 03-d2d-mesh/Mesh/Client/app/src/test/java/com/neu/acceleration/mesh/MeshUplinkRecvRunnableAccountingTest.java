package com.neu.acceleration.mesh;

import com.neu.acceleration.d2d.PeerHelloCodec;
import com.neu.acceleration.d2d.RelaySessionRegistry;
import com.neu.acceleration.d2d.RelayTrafficStats;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;

import org.junit.Test;

import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class MeshUplinkRecvRunnableAccountingTest {
    private static final UUID SESSION_ID =
            UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    @Test
    public void recordsOnlyPacketsAcceptedByRelaySessionQueue() {
        RelaySessionRegistry registry = new RelaySessionRegistry(SESSION_ID, 1);
        registry.register(101, new PeerHelloCodec.Request(1, SESSION_ID, "android-A"));
        RelayTrafficStats stats = new RelayTrafficStats();
        MeshUplinkRecvRunnable runnable = new MeshUplinkRecvRunnable(null, registry, stats);

        assertTrue(runnable.distributeToLocalQueues(packet(101, 1)));
        assertFalse(runnable.distributeToLocalQueues(packet(999, 2)));

        assertEquals(1L, stats.snapshot()
                .get(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED).getPackets());
    }

    private static HonData packet(int connSeq, int dataSeq) {
        HonHdr hdr = new HonHdr(PacketAttribute.packetType.DATAPKG,
                HonHdr.PATH_D2D_1, 1, 1, dataSeq, connSeq, 0);
        return new HonData(hdr, new byte[]{1, 2, 3});
    }
}
