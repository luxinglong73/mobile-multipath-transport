package com.neu.acceleration.thread;
import com.neu.entities.*;
import org.junit.Test;
import java.net.*;
import java.nio.channels.DatagramChannel;
import java.util.concurrent.LinkedBlockingQueue;
import static org.junit.Assert.*;
public class MrttProbeResponderTest {
    @Test public void echoesOnlyEstablishedSessionAndPathWithoutBusinessState() throws Exception {
        MappingTable.mapList.clear();
        try (DatagramSocket client = new DatagramSocket(0, InetAddress.getLoopbackAddress());
             DatagramChannel server = DatagramChannel.open()) {
            client.setSoTimeout(1000);
            InetSocketAddress source = new InetSocketAddress(InetAddress.getLoopbackAddress(),client.getLocalPort());
            MappingTable map = new MappingTable(77,HonHdr.PATH_D2D_2,source,
                    InetAddress.getByName("10.0.0.2"),new LinkedBlockingQueue<>(),new LinkMsg());
            MappingTable.mapList.add(map);
            HonData probe = packet(77,HonHdr.PATH_D2D_2);
            assertFalse(MrttProbeResponder.reply(packet(78,HonHdr.PATH_D2D_2),source,server));
            assertFalse(MrttProbeResponder.reply(packet(77,HonHdr.PATH_WIFI),source,server));
            assertFalse(MrttProbeResponder.reply(probe,new InetSocketAddress("127.0.0.1",source.getPort()+1),server));
            assertTrue(MrttProbeResponder.reply(probe,source,server));
            DatagramPacket reply = new DatagramPacket(new byte[100],100); client.receive(reply);
            assertEquals(30,reply.getLength());
            assertArrayEquals(probe.toByteArray(),java.util.Arrays.copyOf(reply.getData(),reply.getLength()));
            assertTrue(map.getQueue().isEmpty()); assertEquals(0,map.getAckTime());
        } finally { MappingTable.mapList.clear(); }
    }
    private static HonData packet(int conn,byte path) {
        return new HonData(new HonHdr(PacketAttribute.packetType.PROBEPKG,path,1,
                HonHdr.MRTT_PROBE_MARKER,0,conn,-1),new byte[0]);
    }
}
