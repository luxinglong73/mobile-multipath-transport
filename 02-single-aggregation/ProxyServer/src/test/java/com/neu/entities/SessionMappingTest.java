package com.neu.entities;

import java.net.InetSocketAddress;
import java.nio.ByteBuffer;
import java.util.HashSet;
import org.junit.After;
import org.junit.Test;
import static org.junit.Assert.*;

public class SessionMappingTest {
    private HonHdr link(int session,byte path) { return new HonHdr(PacketAttribute.packetType.LINK,path,1,1,0,session); }
    private InetSocketAddress origin(int port) { return new InetSocketAddress("127.0.0.1",port); }
    private HonData data(MappingTable m,int session,byte path) {
        byte[] body=new byte[20];body[0]=0x45;body[3]=20;
        System.arraycopy(m.getMappedIP().getAddress(),0,body,12,4);
        body[16]=1;body[17]=1;body[18]=1;body[19]=1;
        return new HonData(new HonHdr(PacketAttribute.packetType.DATAPKG,path,1,1,7,session),body);
    }
    @After public void clean() {
        HashSet<LinkMsg> shared=new HashSet<>();for(MappingTable p:MappingTable.mapList) shared.add(p.getLinkMsg());
        for(LinkMsg state:shared) state.destroy();
        MappingTable.mapList.clear();MappingTable.addrMap.clear();
        MappingTable.addrPool=new boolean[256];MappingTable.addrPool[0]=true;MappingTable.addrPool[1]=true;
    }
    @Test public void secondPathAndRepeatedLinkDoNotResetSharedWindow() {
        MappingTable wifi=MappingTable.link("phone",link(201,HonHdr.PATH_WIFI),origin(10000));
        assertFalse(wifi.getLinkMsg().markReceived(7));wifi.getLinkMsg().dataSeq.set(37);
        MappingTable lte=MappingTable.link("phone",link(201,HonHdr.PATH_LTE),origin(10001));
        assertSame(wifi.getLinkMsg(),lte.getLinkMsg());assertTrue(lte.getLinkMsg().markReceived(7));
        MappingTable.link("phone",link(201,HonHdr.PATH_WIFI),origin(10000));
        assertEquals(37,wifi.getLinkMsg().dataSeq.get());
        assertEquals(2,MappingTable.mapList.size());
    }
    @Test public void reconnectRetiresOldLinkAndUplinkAndClearsPendingCopies() {
        MappingTable wifi=MappingTable.link("phone",link(201,HonHdr.PATH_WIFI),origin(10000));
        MappingTable lte=MappingTable.link("phone",link(201,HonHdr.PATH_LTE),origin(10001));
        wifi.queue.offer(data(wifi,201,HonHdr.PATH_WIFI));lte.queue.offer(data(lte,201,HonHdr.PATH_LTE));
        wifi.getLinkMsg().markReceived(7);
        MappingTable current=MappingTable.link("phone",link(202,HonHdr.PATH_WIFI),origin(10002));
        assertSame(wifi,current);assertTrue(wifi.queue.isEmpty());assertTrue(lte.queue.isEmpty());
        assertFalse(wifi.getLinkMsg().markReceived(7));
        assertFalse(MappingTable.acceptsSession(data(wifi,201,HonHdr.PATH_WIFI)));
        assertTrue(MappingTable.acceptsSession(data(wifi,202,HonHdr.PATH_WIFI)));
        assertNull(MappingTable.link("phone",link(201,HonHdr.PATH_WIFI),origin(10003)));
        assertEquals(origin(10002),wifi.getOrigAddr());assertEquals(202,wifi.getLinkMsg().getSession());
        assertFalse(MappingTable.isCurrentId("phone",201));assertTrue(MappingTable.isCurrentId("phone",202));
    }
    @Test public void newSessionSecondPathReconfirmsBeforeDownlinkUse() {
        MappingTable wifi=MappingTable.link("phone",link(201,HonHdr.PATH_WIFI),origin(10000));
        MappingTable lte=MappingTable.link("phone",link(201,HonHdr.PATH_LTE),origin(10001));
        MappingTable.link("phone",link(202,HonHdr.PATH_WIFI),origin(10002));
        assertNotEquals(lte.getConnSeq(),lte.getLinkMsg().getSession());
        HonData packet=data(lte,202,HonHdr.PATH_LTE);
        assertTrue(MappingTable.acceptsSession(packet));
        MappingTable.update(ByteBuffer.wrap(packet.toByteArray()),origin(10004));
        assertEquals(202,lte.getConnSeq());assertEquals(origin(10004),lte.getOrigAddr());
        assertEquals(wifi.getLinkMsg().getSession(),lte.getLinkMsg().getSession());
    }
    @Test public void independentPhonesDoNotRetireEachOther() {
        MappingTable a=MappingTable.link("a",link(201,HonHdr.PATH_WIFI),origin(10000));
        MappingTable b=MappingTable.link("b",link(301,HonHdr.PATH_LTE),origin(10001));
        assertNotEquals(a.getMappedIP(),b.getMappedIP());
        MappingTable.link("a",link(202,HonHdr.PATH_WIFI),origin(10002));
        assertTrue(MappingTable.acceptsSession(data(b,301,HonHdr.PATH_LTE)));
    }
    @Test public void realWireHeaderCarriesSessionWithoutChanging26ByteLayout() {
        MappingTable map=MappingTable.link("phone",link(192845,HonHdr.PATH_LTE),origin(10000));
        HonData sent=data(map,map.getLinkMsg().getSession(),HonHdr.PATH_LTE);
        byte[] wire=sent.toByteArray();assertEquals(46,wire.length);
        HonData decoded=new HonData(wire);assertEquals(192845,decoded.getHdr().getConnSeq());
        assertEquals(192845,ByteBuffer.wrap(wire).getInt(20));
    }
}
