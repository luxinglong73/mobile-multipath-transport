package com.neu.acceleration.d2d;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;

import org.junit.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class RelaySessionRegistryTest {
    private static final UUID SESSION_ID = UUID.fromString("123e4567-e89b-12d3-a456-426614174000");

    @Test
    public void registersTwoClientsAndRejectsThirdOrMismatchedIdentity() {
        RelaySessionRegistry registry = new RelaySessionRegistry(SESSION_ID, 2, 8);

        assertEquals(PeerHelloCodec.Status.ACCEPTED,
                registry.register(101, request(1, SESSION_ID, "android-A")));
        assertEquals(PeerHelloCodec.Status.ACCEPTED,
                registry.register(202, request(2, SESSION_ID, "android-B")));
        assertEquals(PeerHelloCodec.Status.FULL,
                registry.register(303, request(3, SESSION_ID, "android-C")));
        assertEquals(PeerHelloCodec.Status.SESSION_MISMATCH,
                registry.register(404, request(4, UUID.randomUUID(), "android-D")));
        assertEquals(PeerHelloCodec.Status.IDENTITY_CONFLICT,
                registry.register(101, request(5, SESSION_ID, "android-X")));
        assertEquals(2, registry.size());
    }

    @Test
    public void routesSameD2dPathToDifferentQueuesByConnSeq() {
        RelaySessionRegistry registry = registryWithTwoClients();
        HonData first = packet(101, 1, PacketAttribute.packetType.DATAPKG);
        HonData second = packet(202, 2, PacketAttribute.packetType.DATAPKG);

        assertTrue(registry.offerUplink(first));
        assertTrue(registry.offerUplink(second));
        assertTrue(registry.offerDownlink(first));
        assertTrue(registry.offerDownlink(second));

        assertEquals(first, registry.getSession(101).getUplinkQueue().poll());
        assertEquals(second, registry.getSession(202).getUplinkQueue().poll());
        assertEquals(first, registry.getSession(101).getDownlinkQueue().poll());
        assertEquals(second, registry.getSession(202).getDownlinkQueue().poll());
        assertFalse(registry.offerUplink(packet(999, 3, PacketAttribute.packetType.DATAPKG)));
    }

    @Test
    public void boundedQueueKeepsControlPacketByEvictingNewestData() {
        RelaySessionRegistry registry = new RelaySessionRegistry(SESSION_ID, 1, 2);
        registry.register(101, request(1, SESSION_ID, "android-A"));
        HonData data1 = packet(101, 1, PacketAttribute.packetType.DATAPKG);
        HonData data2 = packet(101, 2, PacketAttribute.packetType.DATAPKG);
        HonData control = packet(101, 3, PacketAttribute.packetType.LINK);

        assertTrue(registry.offerDownlink(data1));
        assertTrue(registry.offerDownlink(data2));
        assertTrue(registry.offerDownlink(control));

        assertEquals(control, registry.getSession(101).getDownlinkQueue().poll());
        assertEquals(data1, registry.getSession(101).getDownlinkQueue().poll());
        assertNull(registry.getSession(101).getDownlinkQueue().poll());
    }

    @Test
    public void fairDrainUsesThirtyTwoPacketQuantumAndRotatesFirstClient() {
        RelaySessionRegistry registry = new RelaySessionRegistry(SESSION_ID, 2, 128);
        registry.register(101, request(1, SESSION_ID, "android-A"));
        registry.register(202, request(2, SESSION_ID, "android-B"));
        for (int i = 0; i < 40; i++) {
            registry.offerUplink(packet(101, i, PacketAttribute.packetType.DATAPKG));
            registry.offerUplink(packet(202, i, PacketAttribute.packetType.DATAPKG));
        }

        List<RelaySessionRegistry.RoutedPacket> firstRound = registry.drainUplinkFair(32, 64);
        assertEquals(64, firstRound.size());
        assertEquals(101, firstRound.get(0).getSession().getConnSeq());
        assertEquals(101, firstRound.get(31).getSession().getConnSeq());
        assertEquals(202, firstRound.get(32).getSession().getConnSeq());

        List<RelaySessionRegistry.RoutedPacket> secondRound = registry.drainUplinkFair(32, 16);
        assertEquals(16, secondRound.size());
        assertEquals(202, secondRound.get(0).getSession().getConnSeq());
        assertNotNull(secondRound.get(0).getPacket());
    }

    private RelaySessionRegistry registryWithTwoClients() {
        RelaySessionRegistry registry = new RelaySessionRegistry(SESSION_ID, 2, 8);
        registry.register(101, request(1, SESSION_ID, "android-A"));
        registry.register(202, request(2, SESSION_ID, "android-B"));
        return registry;
    }

    private PeerHelloCodec.Request request(int virtualAddress, UUID sessionId, String androidId) {
        return new PeerHelloCodec.Request(virtualAddress, sessionId, androidId);
    }

    private HonData packet(int connSeq, int dataSeq, PacketAttribute.packetType type) {
        HonHdr hdr = new HonHdr(type, HonHdr.PATH_D2D_1, 1, 1, dataSeq, connSeq, 0);
        return new HonData(hdr, new byte[]{1, 2, 3});
    }
}
