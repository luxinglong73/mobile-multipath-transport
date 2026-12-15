package com.neu.acceleration.thread;
import com.neu.entities.LinkMsg;
import org.junit.Test;
import java.net.InetAddress;
import java.io.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.Assert.*;

public class PingRegressionTest {
    @Test public void nullDestinationDuringOutputDoesNotCrashAndProcessIsReleased() throws Exception {
        LinkMsg link=new LinkMsg();link.destroy();
        link.dstIP=InetAddress.getByName("127.0.0.1");
        CountDownLatch destroyed=new CountDownLatch(1);
        Process fake=new Process() {
            public OutputStream getOutputStream(){return new ByteArrayOutputStream();}
            public InputStream getInputStream(){
                link.dstIP=null;
                return new ByteArrayInputStream("64 bytes: icmp_seq=1 ttl=64 time=12.5 ms\n".getBytes());
            }
            public InputStream getErrorStream(){return new ByteArrayInputStream(new byte[0]);}
            public int waitFor(){return 0;} public int exitValue(){return 0;}
            public void destroy(){destroyed.countDown();}
        };
        PingRunnable task=new PingRunnable(link) {
            protected Process startProbe(InetAddress target){return fake;}
        };
        AtomicReference<Throwable> error=new AtomicReference<>();
        Thread worker=new Thread(task);worker.setUncaughtExceptionHandler((t,e)->error.set(e));
        worker.start();
        try {assertTrue(destroyed.await(2,TimeUnit.SECONDS));}
        finally {task.cancel();worker.interrupt();worker.join(2000);link.destroy();}
        assertNull(error.get());assertFalse(worker.isAlive());assertEquals(0,link.delay,0);
    }
    @Test public void parseRealReplyButNotSummaryOrUnreachable() {
        LinkMsg link=new LinkMsg();
        try {
            PingRunnable task=new PingRunnable(link);
            assertEquals(12.34f,task.getDelay("64 bytes: icmp_seq=1 ttl=55 time=12.34 ms"),0.001f);
            assertEquals(-1,task.getDelay("Destination Host Unreachable"),0);
            assertEquals(-1,task.getDelay("rtt min/avg/max/mdev = 1/2/3/4 ms"),0);
        } finally {link.destroy();}
    }
}
