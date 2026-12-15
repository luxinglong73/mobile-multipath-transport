package com.neu.acceleration.thread;

import android.os.ParcelFileDescriptor;
import android.util.Log;
import com.neu.acceleration.debug.DelayCount;
import com.neu.entities.HonData;
import com.neu.acceleration.controller.Downlink;
import com.neu.entities.components.SplbVpnService;
import com.neu.acceleration.debug.Output;

import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

public class VpnWriteRunnable implements Runnable {
    private ParcelFileDescriptor vpnInterface;
    
    // 批量取包的最大数量
    private static final int BATCH_SIZE = 100;

    public VpnWriteRunnable(ParcelFileDescriptor vpnInterface) {
        this.vpnInterface = vpnInterface;
    }

    @Override
    public void run() {
        if (Output.showThreadMsg)
            Log.i("Thread_Msg", "running VpnWriteThread!");

        FileOutputStream out = new FileOutputStream(vpnInterface.getFileDescriptor());
        
        // 复用批量列表，避免每次循环创建
        List<HonData> batch = new ArrayList<>(BATCH_SIZE);

        try {
            while (!Thread.currentThread().isInterrupted()) {
                HonData first;
                try {
                    // 阻塞等待第一个包
                    first = Downlink.getInstance().queue.take();
                } catch (InterruptedException e) {
                    Log.i("Thread_Msg", "queue interrupted on VpnWriteThread!");
                    Thread.currentThread().interrupt();
                    break;
                }
                
                // 添加第一个包
                batch.add(first);
                
                // 非阻塞批量取出队列中积压的包（最多 BATCH_SIZE-1 个）
                Downlink.getInstance().queue.drainTo(batch, BATCH_SIZE - 1);
                
                // 批量写入 TUN
                for (int i = 0; i < batch.size(); i++) {
                    HonData honData = batch.get(i);
                    byte[] packet = honData.getData();
                    
                    if (packet != null && packet.length > 0 && packet[0] != 0) {
                        out.write(packet);

                        // 调试用
                        if (Output.showPacketDelay) {
                            DelayCount.printDelay(
                                DelayCount.getNanoDelay(honData.getHdr().getTimeStamp()),
                                DelayCount.Type.downlink
                            );
                        }
                        if (Output.showTunMsg)
                            Log.i("Write", SplbVpnService.toHexString(packet));
                    }
                }
                
                // 清空批量列表供下次复用
                batch.clear();
            }
        } catch (IOException e) {
            e.printStackTrace();
        } finally {
            try {
                out.close();
            } catch (IOException e) {
                e.printStackTrace();
            }
        }
        Log.i("Thread_Msg", "VpnWriteThread closed!");
    }
}
