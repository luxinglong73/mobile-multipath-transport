package com.neu.acceleration.thread;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class UplinkTunWriterTest {
    @Test
    public void shouldWritePacketsInSubmissionOrder() throws Exception {
        List<Integer> written = new CopyOnWriteArrayList<>();
        CountDownLatch completed = new CountDownLatch(3);
        UplinkTunWriter writer = new UplinkTunWriter(
                8,
                data -> written.add(asSeq(data)),
                "test-uplink-tun-writer"
        );

        try {
            writer.submit(1, packet(1), completed::countDown);
            writer.submit(2, packet(2), completed::countDown);
            writer.submit(3, packet(3), completed::countDown);

            assertTrue(completed.await(1, TimeUnit.SECONDS));
            assertEquals(Arrays.asList(1, 2, 3), written);
        } finally {
            writer.shutdownNow();
        }
    }

    private static byte[] packet(int seq) {
        return ByteBuffer.allocate(4).putInt(seq).array();
    }

    private static int asSeq(byte[] packet) {
        return ByteBuffer.wrap(packet).getInt();
    }
}
