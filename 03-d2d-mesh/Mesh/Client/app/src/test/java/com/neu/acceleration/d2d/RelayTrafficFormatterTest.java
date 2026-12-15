package com.neu.acceleration.d2d;

import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;

import org.junit.Test;

import java.util.Arrays;

import static org.junit.Assert.assertTrue;

public class RelayTrafficFormatterTest {

    @Test
    public void formatsAggregateAndTwoClientTrafficForDemo() {
        RelayTrafficStats stats = new RelayTrafficStats();
        stats.record(RelayTrafficStats.Leg.D2D_UPLINK_RECEIVED, packet(101), 100, true);
        stats.record(RelayTrafficStats.Leg.LTE_UPLINK_SENT, packet(101), 100, true);
        stats.record(RelayTrafficStats.Leg.LTE_DOWNLINK_RECEIVED, packet(202), 200, true);
        stats.record(RelayTrafficStats.Leg.D2D_DOWNLINK_SENT, packet(202), 200, true);

        String text = RelayTrafficFormatter.format(
                stats.snapshot(), Arrays.asList(101, 202), 2, 100.0, 200.0);

        assertTrue(text.contains("在线终端：2/2"));
        assertTrue(text.contains("D2D 上行接收：1 包"));
        assertTrue(text.contains("LTE 上行发送：1 包"));
        assertTrue(text.contains("LTE 下行接收：1 包"));
        assertTrue(text.contains("D2D 下行发送：1 包"));
        assertTrue(text.contains("终端 1"));
        assertTrue(text.contains("终端 2"));
        assertTrue(text.contains("上行 1 包"));
        assertTrue(text.contains("下行 1 包"));
    }

    private static HonData packet(int connSeq) {
        return new HonData(new HonHdr(PacketAttribute.packetType.DATAPKG,
                HonHdr.PATH_D2D_1, 1, 1, 1, connSeq, 1), new byte[70]);
    }
}
