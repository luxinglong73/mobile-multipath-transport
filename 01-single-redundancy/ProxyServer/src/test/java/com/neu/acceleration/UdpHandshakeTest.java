package com.neu.acceleration;
import com.neu.entities.*;
import com.neu.acceleration.thread.UplinkRecvRunnable;
import org.junit.Test;
import java.net.*;
import java.util.*;
import java.nio.charset.StandardCharsets;
import static org.junit.Assert.*;

/** Real receive loops and loopback UDP; does not initialize JNI/TUN. */
public class UdpHandshakeTest {
    @Test public void malformedPacketsDoNotKillEitherLaneAndBothLinksShareAddress() throws Exception {
        java.nio.channels.DatagramChannel wifiSocket=java.nio.channels.DatagramChannel.open();
        java.nio.channels.DatagramChannel lteSocket=java.nio.channels.DatagramChannel.open();
        wifiSocket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(),0));
        lteSocket.bind(new InetSocketAddress(InetAddress.getLoopbackAddress(),0));
        Thread wifi=new Thread(new UplinkRecvRunnable(HonHdr.PATH_WIFI,wifiSocket));
        Thread lte=new Thread(new UplinkRecvRunnable(HonHdr.PATH_LTE,lteSocket));
        wifi.start();lte.start();
        try(DatagramSocket client=new DatagramSocket()) {
            client.setSoTimeout(2000);
            byte[] mapped=null;
            for(byte path:new byte[]{HonHdr.PATH_LTE,HonHdr.PATH_WIFI}) {
                int port=path==HonHdr.PATH_WIFI?wifiSocket.socket().getLocalPort():lteSocket.socket().getLocalPort();
                byte[] invalid=new byte[26];invalid[24]=99;invalid[25]=path;
                for(byte[] bytes:new byte[][]{new byte[5],invalid}) {
                    client.send(new DatagramPacket(bytes,bytes.length,InetAddress.getLoopbackAddress(),port));
                }
                HonData link=new HonData(new HonHdr(PacketAttribute.packetType.LINK,path,1,1,0,94731),
                        "loopback-phone".getBytes(StandardCharsets.US_ASCII));
                byte[] wire=link.toByteArray();
                client.send(new DatagramPacket(wire,wire.length,InetAddress.getLoopbackAddress(),port));
                DatagramPacket reply=new DatagramPacket(new byte[1600],1600);
                client.receive(reply);
                HonData decoded=new HonData(Arrays.copyOf(reply.getData(),reply.getLength()));
                assertEquals(PacketAttribute.packetType.LINK,decoded.getHdr().getType());
                assertEquals(94731,decoded.getHdr().getConnSeq());assertEquals(path,decoded.getHdr().getPathNum());
                if(mapped==null)mapped=decoded.getData();else assertArrayEquals(mapped,decoded.getData());
            }
            assertTrue(wifi.isAlive());assertTrue(lte.isAlive());
            assertEquals(2,MappingTable.mapList.size());
            assertSame(MappingTable.mapList.get(0).getLinkMsg(),MappingTable.mapList.get(1).getLinkMsg());
        } finally {
            wifi.interrupt();lte.interrupt();
            wifiSocket.close();lteSocket.close();
            wifi.join(2000);lte.join(2000);
            for(MappingTable p:MappingTable.mapList)p.getLinkMsg().destroy();
            MappingTable.mapList.clear();MappingTable.addrMap.clear();
        }
        assertFalse(wifi.isAlive());assertFalse(lte.isAlive());
    }
}
