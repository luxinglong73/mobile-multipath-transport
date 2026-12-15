package com.neu.acceleration.d2d;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;

import org.junit.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class RelayTrafficStatsTest {

    @Test
    public void acceptedDataPacketsUpdateAllLegsAndSessionCounters() {
        AtomicLong now = new AtomicLong(1_000L);
        RelayTrafficStats stats = new RelayTrafficStats(now::get);
        HonData packet = packet(PacketAttribute.packetType.DATAPKG, 101, 70);

        stats.record(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED, packet, 100, true);
        stats.record(RelayTrafficStats.Leg.LTE_UPLINK_SENT, packet, 100, true);
        stats.record(RelayTrafficStats.Leg.LTE_DOWNLINK_RECEIVED, packet, 100, true);
        stats.record(RelayTrafficStats.Leg.D2D_DOWNLINK_SENT, packet, 100, true);

        RelayTrafficStats.Snapshot snapshot = stats.snapshot();
        for (RelayTrafficStats.Leg leg : RelayTrafficStats.Leg.values()) {
            assertEquals(1L, snapshot.get(leg).getPackets());
            assertEquals(100L, snapshot.get(leg).getBytes());
        }
        assertEquals(1L, snapshot.getSession(101)
                .get(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED).getPackets());
        assertEquals(1L, snapshot.getSession(101)
                .get(RelayTrafficStats.Leg.D2D_DOWNLINK_SENT).getPackets());
        assertTrue(snapshot.isActive(2_000L));
    }

    @Test
    public void rejectedOrControlPacketsDoNotCreateBusinessTraffic() {
        AtomicLong now = new AtomicLong(1_000L);
        RelayTrafficStats stats = new RelayTrafficStats(now::get);

        stats.record(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED,
                packet(PacketAttribute.packetType.DATAPKG, 101, 10), 40, false);
        stats.record(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED,
                packet(PacketAttribute.packetType.LINK, 101, 10), 40, true);

        RelayTrafficStats.Snapshot snapshot = stats.snapshot();
        assertEquals(0L, snapshot.get(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED).getPackets());
        assertFalse(snapshot.isActive(2_000L));
    }

    @Test
    public void snapshotCalculatesRateAndBecomesIdleAfterTimeout() {
        AtomicLong now = new AtomicLong(1_000L);
        RelayTrafficStats stats = new RelayTrafficStats(now::get);
        RelayTrafficStats.Snapshot before = stats.snapshot();

        stats.record(RelayTrafficStats.Leg.LTE_UPLINK_SENT,
                packet(PacketAttribute.packetType.DATAPKG, 202, 70), 1_000, true);
        now.set(2_000L);
        RelayTrafficStats.Snapshot after = stats.snapshot();

        assertEquals(1_000.0,
                after.bytesPerSecondSince(before, RelayTrafficStats.Leg.LTE_UPLINK_SENT), 0.001);
        now.set(4_001L);
        assertFalse(stats.snapshot().isActive(2_000L));
    }

    @Test
    public void resetStartsANewRelaySessionView() {
        RelayTrafficStats stats = new RelayTrafficStats(System::currentTimeMillis);
        stats.record(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED,
                packet(PacketAttribute.packetType.DATAPKG, 303, 10), 40, true);

        stats.reset();

        assertEquals(0L, stats.snapshot()
                .get(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED).getPackets());
        assertTrue(stats.snapshot().getSessions().isEmpty());
    }

    @Test
    public void wireLengthDoesNotRequirePacketReserialization() {
        assertEquals(100, RelayTrafficStats.wireBytes(
                packet(PacketAttribute.packetType.DATAPKG, 404, 70)));
    }

    private static HonData packet(PacketAttribute.packetType type, int connSeq, int payloadBytes) {
        return new HonData(new HonHdr(type, HonHdr.PATH_D2D_1,
                1, 1, 1, connSeq, 1), new byte[payloadBytes]);
    }
}
