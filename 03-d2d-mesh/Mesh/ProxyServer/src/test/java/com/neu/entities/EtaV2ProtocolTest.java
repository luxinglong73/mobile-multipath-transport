package com.neu.entities;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class EtaV2ProtocolTest {
    @Test
    public void distinguishesV1AndV2HeadersAndParsesDeliveryAck() {
        HonHdr v1 = new HonHdr(PacketAttribute.packetType.DATAPKG,
                HonHdr.PATH_LTE, 1, 1, 7, 8, 9);
        HonHdr v2 = new HonHdr(PacketAttribute.packetType.DATAPKG,
                HonHdr.PATH_LTE, HonHdr.ETA_V2_PROBE_MAGIC,
                HonHdr.ETA_V2_PATH_SEQ, 7, 8, 9);
        HonHdr delivery = new HonHdr(PacketAttribute.packetType.DELIVERY_ACK,
                HonHdr.PATH_LTE, HonHdr.ETA_V2_PROBE_MAGIC,
                HonHdr.ETA_V2_PATH_SEQ, 7, 8, 9);

        assertFalse(HonHdr.isEtaV2Packet(new HonHdr(v1.toByteArray())));
        assertTrue(HonHdr.isEtaV2Packet(new HonHdr(v2.toByteArray())));
        assertEquals(PacketAttribute.packetType.DELIVERY_ACK,
                new HonHdr(delivery.toByteArray()).getType());
    }
}
