package com.neu.acceleration.thread;
import com.neu.entities.*;
import java.net.*;
import java.nio.channels.DatagramChannel;
import java.util.*;
import java.util.concurrent.*;
import java.lang.reflect.Field;
import org.junit.Test;
import static org.junit.Assert.*;
public class AggregateUdpDataTest {
 @Test public void realUdpAckEveryPacketReordersOnceAndRejectsOldSession() throws Exception {
  UplinkTunWriter writer=UplinkTunWriter.getInstance();
  Field field=UplinkTunWriter.class.getDeclaredField("packetWriter");field.setAccessible(true);
  Object saved=field.get(writer);List<Integer> received=new CopyOnWriteArrayList<>();
  field.set(writer,(UplinkTunWriter.PacketWriter)p->received.add(p[19]&255));
  DatagramChannel channel=DatagramChannel.open();channel.bind(new InetSocketAddress("127.0.0.1",0));
  Thread receiver=new Thread(new UplinkRecvRunnable(HonHdr.PATH_LTE,channel));receiver.start();
  try(DatagramSocket client=new DatagramSocket()) {
   client.setSoTimeout(1000);
   HonHdr link=new HonHdr(PacketAttribute.packetType.LINK,HonHdr.PATH_LTE,1,1,0,71);
   send(client,channel,new HonData(link,"data-test".getBytes("UTF-8")));
   byte[] ip=receive(client).getData();
   for(int seq:new int[]{1,3,2,2}) {
    byte[] body=new byte[20];body[0]=0x45;body[3]=20;System.arraycopy(ip,0,body,12,4);body[16]=1;body[19]=(byte)seq;
    HonHdr hdr=new HonHdr(PacketAttribute.packetType.DATAPKG,HonHdr.PATH_LTE,1,1,seq,71);hdr.setTimeStamp(System.nanoTime());
    send(client,channel,new HonData(hdr,body));HonData ack=receive(client);
    assertEquals(26,ack.toByteArray().length);assertEquals(PacketAttribute.packetType.ACKPKG,ack.getHdr().getType());
    assertEquals(seq,ack.getHdr().getDataSeq());assertEquals(hdr.getTimeStamp(),ack.getHdr().getTimeStamp());assertEquals(HonHdr.PATH_LTE,ack.getHdr().getPathNum());
   }
   long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(1);while(received.size()<3&&System.nanoTime()<until)Thread.sleep(1);
   assertEquals(Arrays.asList(1,2,3),received);
   link.setConnSeq(72);send(client,channel,new HonData(link,"data-test".getBytes("UTF-8")));receive(client);
   byte[] stale=new byte[20];stale[0]=0x45;stale[3]=20;System.arraycopy(ip,0,stale,12,4);stale[19]=9;
   send(client,channel,new HonData(new HonHdr(PacketAttribute.packetType.DATAPKG,HonHdr.PATH_LTE,1,1,9,71),stale));
   client.setSoTimeout(80);try{receive(client);fail("old session ACKed");}catch(SocketTimeoutException expected){}
   assertEquals(3,received.size());assertTrue(receiver.isAlive());
  }finally{receiver.interrupt();channel.close();receiver.join(1000);for(MappingTable m:MappingTable.mapList)m.getLinkMsg().destroy();MappingTable.mapList.clear();MappingTable.addrMap.clear();field.set(writer,saved);}
 }
 private void send(DatagramSocket client,DatagramChannel channel,HonData p)throws Exception{byte[] wire=p.toByteArray();client.send(new DatagramPacket(wire,wire.length,channel.getLocalAddress()));}
 private HonData receive(DatagramSocket s)throws Exception{DatagramPacket p=new DatagramPacket(new byte[1600],1600);s.receive(p);return new HonData(Arrays.copyOf(p.getData(),p.getLength()));}
}
