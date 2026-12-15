package com.neu.acceleration.thread;

import com.neu.acceleration.debug.ProxyUplinkTrafficMonitor;
import com.neu.entities.node.ProxyServer;
import com.neu.utils.Util;

import java.io.IOException;
import java.util.concurrent.LinkedBlockingQueue;

/**
 * 将重排完成的上行包按提交顺序单线程写入 TUN。
 */
public class UplinkTunWriter {
    static final int DEFAULT_QUEUE_CAPACITY = 256;

    private static final UplinkTunWriter INSTANCE = new UplinkTunWriter(
            DEFAULT_QUEUE_CAPACITY,
            data -> ProxyServer.getTun().write(Util.byte2Byffer(data)),
            "uplink-tun-writer"
    );

    private final LinkedBlockingQueue<WriteTask> queue;
    private final PacketWriter packetWriter;
    private final Thread worker;
    private final Object writeLock = new Object();
    private volatile boolean running = true;

    public static UplinkTunWriter getInstance() {
        return INSTANCE;
    }

    UplinkTunWriter(int capacity, PacketWriter packetWriter, String threadName) {
        if (capacity <= 0) {
            throw new IllegalArgumentException("capacity must be positive");
        }
        if (packetWriter == null) {
            throw new IllegalArgumentException("packetWriter must not be null");
        }
        queue = new LinkedBlockingQueue<>(capacity);
        this.packetWriter = packetWriter;
        worker = new Thread(this::runLoop, threadName);
        worker.setDaemon(true);
        worker.start();
    }

    public void submit(int seq, byte[] data, Runnable afterWrite) {
        if (data == null) {
            throw new IllegalArgumentException("data must not be null");
        }
        enqueue(new WriteTask(seq, data, afterWrite));
    }

    public void submit(int seq, byte[] data, com.neu.entities.LinkMsg link, int session) {
        WriteTask task = new WriteTask(seq, data, null);
        task.link = link;
        task.session = session;
        enqueue(task);
    }

    private void enqueue(WriteTask task) {
        if (!queue.offer(task)) {
            if (queue.poll() != null) ProxyUplinkTrafficMonitor.getInstance().recordReorderDiscarded(1);
            if (!queue.offer(task)) { ProxyUplinkTrafficMonitor.getInstance().recordReorderDiscarded(1); return; }
        }
        ProxyUplinkTrafficMonitor.getInstance().recordTunSubmitted(task.data.length);
    }

    void shutdownNow() {
        running = false;
        worker.interrupt();
    }

    public int getQueueSize() {
        return queue.size();
    }

    private void runLoop() {
        while (running) {
            try {
                WriteTask task = queue.take();
                if (task.link == null) writeTask(task);
                else synchronized (task.link) {
                    if (task.link.getSession() == task.session) writeTask(task);
                }
            } catch (InterruptedException e) {
                if (!running) {
                    break;
                }
            }
        }
    }

    private void writeTask(WriteTask task) {
        boolean writeSuccess = false;
        try {
            synchronized (writeLock) {
                packetWriter.write(task.data);
            }
            writeSuccess = true;
            ProxyUplinkTrafficMonitor.getInstance().recordTunWritten(task.data.length);
        } catch (IOException e) {
            ProxyUplinkTrafficMonitor.getInstance().recordTunWriteFailure();
            // TUN 写入失败时丢弃当前包，保持工作线程继续处理后续数据。
        }

        if (writeSuccess && task.afterWrite != null) {
            try {
                task.afterWrite.run();
            } catch (RuntimeException e) {
                // 统计回调失败不能终止 TUN 写线程。
            }
        }
    }

    interface PacketWriter {
        void write(byte[] data) throws IOException;
    }

    private static class WriteTask {
        com.neu.entities.LinkMsg link;
        int session;
        final int seq;
        final byte[] data;
        final Runnable afterWrite;

        WriteTask(int seq, byte[] data, Runnable afterWrite) {
            this.seq = seq;
            this.data = data;
            this.afterWrite = afterWrite;
        }
    }
}
