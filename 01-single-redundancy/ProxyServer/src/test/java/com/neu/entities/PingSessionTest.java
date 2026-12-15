package com.neu.entities;
import com.neu.acceleration.thread.PingRunnable;
import org.junit.Test;
import java.net.InetAddress;
import java.lang.reflect.Field;
import static org.junit.Assert.*;
public class PingSessionTest {
    @Test public void reconnectRejectsOldWorkerAndOldDestination() throws Exception {
        LinkMsg link=new LinkMsg();
        try {
            Field field=LinkMsg.class.getDeclaredField("pingTask");field.setAccessible(true);
            InetAddress target=InetAddress.getByName("127.0.0.1");
            link.activateSession(201);link.dstIP=target;
            PingRunnable old=(PingRunnable)field.get(link);
            assertTrue(link.publishPingDelay(old,201,target,23));
            link.activateSession(202);
            assertFalse(link.publishPingDelay(old,201,target,99));
            link.dstIP=target;
            assertFalse(link.publishPingDelay(old,202,target,99));
            PingRunnable current=(PingRunnable)field.get(link);
            assertTrue(link.publishPingDelay(current,202,target,17));
            link.dstIP=null;
            assertFalse(link.publishPingDelay(current,202,target,98));
            assertEquals(17,link.delay,0);
        } finally {link.destroy();}
    }
}
