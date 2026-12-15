package com.neu.acceleration.thread;
import com.neu.entities.*;
import com.neu.acceleration.controller.Uplink;
import java.util.concurrent.LinkedBlockingDeque;
import org.junit.*;
import static org.junit.Assert.*;
public class AggregateReceiveTest {
 private final Uplink uplink=Uplink.getInstance();
 private LinkedBlockingDeque<HonData> queue;
 private DownlinkRecvRunnable receiver;
 @Before public void setup(){uplink.stop();uplink.beginSession();queue=new LinkedBlockingDeque<>(256);receiver=new DownlinkRecvRunnable(HonHdr.PATH_LTE,queue,LinkMsg.getInstance().getLteLock());}
 @After public void close(){uplink.stop();MyClientSocket.isLteReady=false;}
 private HonData packet(int seq,int session){byte[] p=new byte[20];p[0]=0x45;p[3]=20;return new HonData(new HonHdr(PacketAttribute.packetType.DATAPKG,HonHdr.PATH_LTE,1,1,seq,session),p);}
 @Test public void wifiHandshakeAloneMustNotStartLteDownlinkVpn() {
  DownlinkRecvRunnable wifi=new DownlinkRecvRunnable(HonHdr.PATH_WIFI,queue,LinkMsg.getInstance().getWifiLock());
  HonHdr hdr=new HonHdr(PacketAttribute.packetType.LINK,HonHdr.PATH_WIFI,1,1,0,uplink.getConnSeq());
  wifi.handlePacket(new HonData(hdr,new byte[]{10,0,0,2}));assertNull(LinkMsg.getInstance().getMappedIP());
  hdr.setPathNum(HonHdr.PATH_LTE);receiver.handlePacket(new HonData(hdr,new byte[]{10,0,0,2}));assertEquals("10.0.0.2",LinkMsg.getInstance().getMappedIP());
 }
 @Test public void continuousSequencesAndDuplicates(){for(int n:new int[]{999999,1000000,1000001,Integer.MAX_VALUE,Integer.MIN_VALUE}){HonData p=packet(n,uplink.getConnSeq());receiver.handlePacket(p);receiver.handlePacket(p);}assertEquals(5,queue.size());}
 @Test public void reconnectRejectsOldDataAndAck(){int old=uplink.getConnSeq();uplink.beginSession();receiver.handlePacket(packet(1,old));assertTrue(queue.isEmpty());MyClientSocket.isLteReady=true;MyClientSocket.isWifiReady=false;byte path=uplink.selectPath();HonData data=packet(2,uplink.getConnSeq());data.getHdr().setTimeStamp(System.nanoTime());uplink.prepareSend(data,path);HonHdr ack=new HonHdr(data.getHdr().toByteArray());ack.setType(PacketAttribute.packetType.ACKPKG);ack.setConnSeq(old);receiver.handlePacket(new HonData(ack,new byte[0]));assertEquals(1,uplink.getLteInFlight());ack.setConnSeq(uplink.getConnSeq());receiver.handlePacket(new HonData(ack,new byte[0]));receiver.handlePacket(new HonData(ack,new byte[0]));assertEquals(0,uplink.getLteInFlight());}
 @Test public void slowVpnQueueDoesNotBlockAck(){for(int i=1;i<=1000;i++)receiver.handlePacket(packet(i,uplink.getConnSeq()));assertEquals(256,queue.size());assertEquals(745,queue.peek().getHdr().getDataSeq());assertFalse(LinkMsg.getInstance().hasReceived(1000,true));}
 @Test public void rejectedIpv4DoesNotPoisonWindow(){HonData bad=packet(7,uplink.getConnSeq());bad.getData()[3]=40;receiver.handlePacket(bad);receiver.handlePacket(packet(7,uplink.getConnSeq()));assertEquals(1,queue.size());}
}
