package com.neu.entities;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;

public class MappingTableMultiClientTest {
    @Before
    public void resetMappings() {
        MappingTable.mapList.clear();
        MappingTable.addrMap.clear();
        Arrays.fill(MappingTable.addrPool, false);
        MappingTable.addrPool[0] = true;
        MappingTable.addrPool[1] = true;
    }

    @After
    public void cleanupMappings() {
        MappingTable.mapList.clear();
        MappingTable.addrMap.clear();
    }

    @Test
    public void sameHelperAddressCanRelayTwoIndependentClients() throws Exception {
        InetSocketAddress helper = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41000);

        MappingTable first = MappingTable.update(link("android-A", 101, HonHdr.PATH_D2D_1), helper);
        MappingTable second = MappingTable.update(link("android-B", 202, HonHdr.PATH_D2D_1), helper);

        assertNotEquals(first.getMappedIP(), second.getMappedIP());
        assertEquals(101, first.getConnSeq());
        assertEquals(202, second.getConnSeq());
        assertEquals(helper, first.getOrigAddr());
        assertEquals(helper, second.getOrigAddr());
    }

    @Test
    public void oneClientCanOwnTwoD2dMappingsThroughDifferentHelpers() throws Exception {
        InetSocketAddress helperB = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41001);
        InetSocketAddress helperC = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41002);

        MappingTable lane1 = MappingTable.update(link("android-A", 101, HonHdr.PATH_D2D_1), helperB);
        MappingTable lane2 = MappingTable.update(link("android-A", 101, HonHdr.PATH_D2D_2), helperC);

        assertEquals(lane1.getMappedIP(), lane2.getMappedIP());
        assertSame(lane1.getLinkMsg(), lane2.getLinkMsg());
        assertEquals(helperB, lane1.getOrigAddr());
        assertEquals(helperC, lane2.getOrigAddr());
        assertEquals(2, MappingTable.getByMappedIP(
                MappingTable.mapList, lane1.getMappedIP()).size());
    }

    @Test
    public void reconnectRefreshesConnSeqAndOriginAddress() throws Exception {
        InetSocketAddress oldHelper = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41003);
        InetSocketAddress newHelper = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41004);

        MappingTable original = MappingTable.update(link("android-A", 101, HonHdr.PATH_D2D_1), oldHelper);
        MappingTable reconnected = MappingTable.update(link("android-A", 303, HonHdr.PATH_D2D_1), newHelper);

        assertSame(original, reconnected);
        assertEquals(303, reconnected.getConnSeq());
        assertEquals(newHelper, reconnected.getOrigAddr());
    }

    @Test
    public void newSessionLinkResetsSharedStateAndUpdatesEveryPath() throws Exception {
        InetSocketAddress helperB = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41007);
        InetSocketAddress helperC = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41008);
        MappingTable lane1 = MappingTable.update(link("android-A", 101, HonHdr.PATH_D2D_1), helperB);
        MappingTable lane2 = MappingTable.update(link("android-A", 101, HonHdr.PATH_D2D_2), helperC);
        lane1.getLinkMsg().receeNum[1] = true;
        lane1.getLinkMsg().setForcedD2dPathMask(LinkMsg.D2D_PATH_MASK_ALL);

        MappingTable.update(link("android-A", 303, HonHdr.PATH_D2D_1), helperB);

        assertEquals(303, lane1.getConnSeq());
        assertEquals(303, lane2.getConnSeq());
        assertEquals(0, lane1.getLinkMsg().getForcedD2dPathMask());
        assertEquals(false, lane1.getLinkMsg().receeNum[1]);
    }

    @Test
    public void staleDataCannotChangeActiveConnectionIdentity() throws Exception {
        InetSocketAddress helper = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41009);
        MappingTable active = MappingTable.update(link("android-A", 303, HonHdr.PATH_D2D_1), helper);

        MappingTable stale = MappingTable.update(dataPacket(101, HonHdr.PATH_D2D_1,
                active.getMappedIP()), helper);

        assertSame(active, stale);
        assertEquals(303, active.getConnSeq());
    }

    @Test
    public void bitmapOuterLookupRequiresExactPathAndEndpoint() throws Exception {
        InetSocketAddress source = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41010);
        MappingTable active = MappingTable.update(link("android-A", 404, HonHdr.PATH_LTE), source);

        assertSame(active, MappingTable.resolveOuter(404, HonHdr.PATH_LTE, source));
        assertEquals(null, MappingTable.resolveOuter(404, HonHdr.PATH_D2D_1, source));
        assertEquals(null, MappingTable.resolveOuter(404, HonHdr.PATH_LTE,
                new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41011)));
        assertEquals(1, MappingTable.mapList.size());
    }

    @Test
    public void ltePathControlClearsPolicyWithoutOverwritingHelperMapping() throws Exception {
        InetSocketAddress helper = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41005);
        InetSocketAddress lte = new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 41006);
        MappingTable d2d = MappingTable.update(link("android-A", 101, HonHdr.PATH_D2D_1), helper);
        MappingTable lteMap = MappingTable.update(link("android-A", 101, HonHdr.PATH_LTE), lte);

        MappingTable.update(pathControl("android-A", 101, HonHdr.PATH_D2D_1,
                (byte) 2, (byte) 0x01), helper);
        assertEquals(LinkMsg.D2D_PATH_MASK_1, d2d.getLinkMsg().getForcedD2dPathMask());

        MappingTable controlMap = MappingTable.update(pathControl("android-A", 101,
                HonHdr.PATH_LTE, (byte) 0, (byte) 0), lte);

        assertSame(lteMap, controlMap);
        assertEquals(0, d2d.getLinkMsg().getForcedD2dPathMask());
        assertEquals(helper, d2d.getOrigAddr());
        assertEquals(lte, lteMap.getOrigAddr());
    }

    private ByteBuffer link(String androidId, int connSeq, byte path) {
        HonHdr header = new HonHdr(PacketAttribute.packetType.LINK, path,
                1, 1, 0, connSeq, 0);
        HonData packet = new HonData(header, androidId.getBytes(StandardCharsets.UTF_8));
        return ByteBuffer.wrap(packet.toByteArray());
    }

    private ByteBuffer pathControl(String androidId, int connSeq, byte path,
                                   byte mode, byte mask) {
        byte[] id = androidId.getBytes(StandardCharsets.UTF_8);
        byte[] payload = new byte[id.length + (mode == 2 ? 2 : 1)];
        payload[0] = mode;
        int offset = 1;
        if (mode == 2) {
            payload[1] = mask;
            offset = 2;
        }
        System.arraycopy(id, 0, payload, offset, id.length);
        HonHdr header = new HonHdr(PacketAttribute.packetType.PATHCTRL, path,
                1, 1, 0, connSeq, -1);
        return ByteBuffer.wrap(new HonData(header, payload).toByteArray());
    }

    private ByteBuffer dataPacket(int connSeq, byte path, InetAddress mappedIp) {
        byte[] payload = new byte[20];
        payload[0] = 0x45;
        byte[] address = mappedIp.getAddress();
        System.arraycopy(address, 0, payload, 12, address.length);
        payload[16] = 8;
        payload[17] = 8;
        payload[18] = 8;
        payload[19] = 8;
        HonHdr header = new HonHdr(PacketAttribute.packetType.DATAPKG, path,
                1, 1, 1, connSeq, 0);
        return ByteBuffer.wrap(new HonData(header, payload).toByteArray());
    }
}
