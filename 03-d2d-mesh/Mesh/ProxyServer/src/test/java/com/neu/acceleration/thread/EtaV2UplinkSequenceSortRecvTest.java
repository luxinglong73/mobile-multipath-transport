package com.neu.acceleration.thread;

import com.neu.acceleration.eta.EtaV2DeliveryAckContext;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import org.junit.Test;

import java.net.InetSocketAddress;
import java.nio.channels.DatagramChannel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class EtaV2UplinkSequenceSortRecvTest {
    @Test
    public void onlySuccessfulTunWritesGenerateDeliveryEvents() throws Exception {
        final List<Integer> writes = new ArrayList<>();
        final List<EtaV2UplinkSequenceSortRecv.DeliveryEvent> events = new ArrayList<>();
        EtaV2UplinkSequenceSortRecv sorter = new EtaV2UplinkSequenceSortRecv(
                payload -> writes.add(payload[0] & 0xff));
        DatagramChannel channel = DatagramChannel.open();
        try {
            EtaV2DeliveryAckContext context = new EtaV2DeliveryAckContext(channel,
                    new InetSocketAddress("127.0.0.1", 19001), HonHdr.PATH_LTE, 9, 1);
            EtaV2UplinkSequenceSortRecv.DeliveryListener listener = events::add;

            assertTrue(sorter.put(packet(1, 1), context, listener));
            assertTrue(sorter.put(packet(3, 3), context, listener));
            assertTrue(sorter.put(packet(2, 2), context, listener));

            assertEquals(Arrays.asList(1, 2, 3), writes);
            assertEquals(3, events.size());
            assertEquals(4, events.get(2).getFeedback().nextExpectedSeq);
            assertEquals(0, events.get(2).getFeedback().reorderQueueLength);
        } finally {
            sorter.reset();
            channel.close();
        }
    }

    @Test
    public void failedTunWriteDoesNotCreateDeliveryEvent() throws Exception {
        final List<EtaV2UplinkSequenceSortRecv.DeliveryEvent> events = new ArrayList<>();
        EtaV2UplinkSequenceSortRecv sorter = new EtaV2UplinkSequenceSortRecv(
                payload -> { throw new java.io.IOException("test write failure"); });
        DatagramChannel channel = DatagramChannel.open();
        try {
            EtaV2DeliveryAckContext context = new EtaV2DeliveryAckContext(channel,
                    new InetSocketAddress("127.0.0.1", 19002), HonHdr.PATH_LTE, 9, 1);
            try {
                sorter.put(packet(1, 1), context, events::add);
            } catch (java.io.IOException expected) {
                // expected: no delivery callback is allowed
            }
            assertEquals(0, events.size());
        } finally {
            sorter.reset();
            channel.close();
        }
    }

    private static HonData packet(int sequence, int value) {
        HonHdr header = new HonHdr(PacketAttribute.packetType.DATAPKG,
                HonHdr.PATH_LTE, HonHdr.ETA_V2_PROBE_MAGIC,
                HonHdr.ETA_V2_PATH_SEQ, sequence, 9, 1);
        return new HonData(header, new byte[]{(byte) value});
    }
}
