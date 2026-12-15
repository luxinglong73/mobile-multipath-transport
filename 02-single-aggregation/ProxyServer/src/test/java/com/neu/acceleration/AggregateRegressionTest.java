package com.neu.acceleration;
import com.neu.entities.*;
import java.net.*;
import java.util.*;
import java.util.concurrent.*;
import org.junit.Test;
import static org.junit.Assert.*;
public class AggregateRegressionTest {
 @Test public void wrapAndGapDoNotFreezeOtherTraffic() throws Exception {
  ReorderBuffer b=new ReorderBuffer(); List<Integer> got=new CopyOnWriteArrayList<>();
  CountDownLatch delivered=new CountDownLatch(4);
  b.setDeliverCallback(e->{got.add(e.getKey());delivered.countDown();});
  try {
   b.addAndDeliver(Integer.MAX_VALUE-1,new byte[1]);
   b.addAndDeliver(Integer.MIN_VALUE,new byte[1]);
   b.addAndDeliver(Integer.MAX_VALUE,new byte[1]);
   b.addAndDeliver(Integer.MIN_VALUE+2,new byte[1]);
   assertTrue("missing packet must not impose the old 120ms wait",delivered.await(100,TimeUnit.MILLISECONDS));
   assertEquals(Arrays.asList(Integer.MAX_VALUE-1,Integer.MAX_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE+2),got);
  } finally {b.shutdown();}
 }
 @Test public void minusOneIsASequenceNotInitialization() {
  ReorderBuffer b=new ReorderBuffer();List<Integer> got=new ArrayList<>();b.setDeliverCallback(e->got.add(e.getKey()));
  try {b.addAndDeliver(-2,new byte[1]);b.addAndDeliver(0,new byte[1]);assertEquals(Arrays.asList(-2),got);
   b.addAndDeliver(-1,new byte[1]);assertEquals(Arrays.asList(-2,-1,0),got);
  }finally{b.shutdown();}
 }
 @Test public void downlinkStaysSingleCopyBoundedAndSessionScoped() throws Exception {
  LinkMsg state=new LinkMsg();state.activateSession(23);
  MappingTable lte=new MappingTable(23,HonHdr.PATH_LTE,new InetSocketAddress("127.0.0.1",1),InetAddress.getByName("10.0.0.2"),new LinkedBlockingQueue<>(256),state);
  byte[] packet=new byte[20];packet[0]=0x45;packet[3]=20;
  try {
   state.dataSeq.set(999999);
   for(int i=0;i<1000;i++)assertTrue(Downlink.enqueueDownlink(lte,packet));
   assertEquals(256,lte.getQueue().size());
   assertEquals(1000743,lte.getQueue().peek().getHdr().getDataSeq());
   assertEquals(23,lte.getQueue().peek().getHdr().getConnSeq());
   state.activateSession(24);assertFalse(Downlink.enqueueDownlink(lte,packet));
  }finally{state.destroy();}
 }
 @Test public void receiveWindowAcceptsMillionAndSignedWrapOnce() {
  ReceiveWindow w=new ReceiveWindow();int[] seq={999999,1000000,1000001,Integer.MAX_VALUE,Integer.MIN_VALUE,Integer.MIN_VALUE+1};
  for(int n:seq){assertFalse(w.duplicate(n));assertTrue(w.duplicate(n));}
 }
}
