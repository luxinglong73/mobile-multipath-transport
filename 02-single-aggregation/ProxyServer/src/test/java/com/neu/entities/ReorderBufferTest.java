package com.neu.entities;

import org.junit.Test;

import java.nio.ByteBuffer;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.junit.Assert.assertEquals;

public class ReorderBufferTest {
    @Test
    public void shouldDeliverOutOfOrderPacketsInSequence() {
        ReorderBuffer buffer = new ReorderBuffer();
        List<Integer> delivered = new CopyOnWriteArrayList<>();
        buffer.setDeliverCallback(entry -> delivered.add(asSeq(entry.getValue())));

        try {
            buffer.addAndDeliver(1606, packet(1606));
            buffer.addAndDeliver(1608, packet(1608));
            buffer.addAndDeliver(1607, packet(1607));

            assertEquals(Arrays.asList(1606, 1607, 1608), delivered);
        } finally {
            buffer.shutdown();
        }
    }

    @Test
    public void shouldRestartOrderingAfterSequenceReset() {
        ReorderBuffer buffer = new ReorderBuffer();
        List<Integer> delivered = new CopyOnWriteArrayList<>();
        buffer.setDeliverCallback(entry -> delivered.add(asSeq(entry.getValue())));

        try {
            buffer.addAndDeliver(999999, packet(999999));
            buffer.reset();
            buffer.setDeliverCallback(entry -> delivered.add(asSeq(entry.getValue())));
            buffer.addAndDeliver(0, packet(0));
            buffer.addAndDeliver(1, packet(1));

            assertEquals(Arrays.asList(999999, 0, 1), delivered);
        } finally {
            buffer.shutdown();
        }
    }

    private static byte[] packet(int seq) {
        return ByteBuffer.allocate(4).putInt(seq).array();
    }

    private static int asSeq(byte[] packet) {
        return ByteBuffer.wrap(packet).getInt();
    }
}
