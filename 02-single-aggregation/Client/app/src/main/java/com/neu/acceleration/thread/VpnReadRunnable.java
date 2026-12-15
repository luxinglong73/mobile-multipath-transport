package com.neu.acceleration.thread;

import android.os.Build;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.util.Log;
import androidx.annotation.RequiresApi;
import com.neu.acceleration.controller.AccController;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.debug.DelayCount;
import com.neu.acceleration.debug.Output;
import com.neu.entities.HonData;
import com.neu.entities.HonHdr;
import com.neu.entities.PacketAttribute;
import com.neu.entities.TestData;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.components.SplbVpnService;
import com.neu.utils.Util;

import java.io.FileInputStream;
import java.io.IOException;
import java.nio.ByteBuffer;

public class VpnReadRunnable implements Runnable {
    private final ParcelFileDescriptor vpnInterface;
    private long lastServerAddress = -1;
    private long lastServerUpdateMs;

    public VpnReadRunnable(ParcelFileDescriptor vpnInterface) {
        this.vpnInterface = vpnInterface;
    }

    @RequiresApi(api = Build.VERSION_CODES.N)
    @Override
    public void run() {
        if (Output.showThreadMsg) {
            Log.i("Thread_Msg", "running VpnReadThread!");
        }

        FileInputStream in = new FileInputStream(vpnInterface.getFileDescriptor());
        byte[] packet = new byte[PacketAttribute.BUF_LENGTH];
        Uplink.getInstance().startTrafficMonitor();

        try {
            int dataSeq = 1;
            final int session = Uplink.getInstance().getConnSeq();
            while (!Thread.currentThread().isInterrupted() && session == Uplink.getInstance().getConnSeq()) {
                PacketAttribute.packetType packetType = PacketAttribute.packetType.DATAPKG;
                int length = in.read(packet);
                if (length <= 0) {
                    continue;
                }

                byte[] data = new byte[length];
                System.arraycopy(packet, 0, data, 0, length);

                if (!com.neu.entities.Ipv4Packet.valid(data)) continue;

                if (Output.showKernelDelay) {
                    recordKernelDelay(data);
                }
                if (Output.showTunMsg) {
                    Log.i("Read", SplbVpnService.toHexString(data));
                }

                Uplink uplink = Uplink.getInstance();
                uplink.recordTunRead(length);
                synchronized (uplink) {
                if (session != uplink.getConnSeq()) break;
                if (!AccController.isTestThrow) {
                    byte pathNum = uplink.selectPath();
                    if (pathNum != 0) {
                        HonHdr hdr = new HonHdr(packetType, pathNum, 1, 1, dataSeq, session);
                        if (Output.showPacketDelay) {
                            hdr.setTimeStamp(System.nanoTime());
                        }
                        uplink.sendPacket(new HonData(hdr, data));
                    } else {
                        uplink.recordNoPath();
                    }
                }

                }
                updateServerAddress(data, uplink);
                dataSeq++;
            }
        } catch (IOException e) {
            e.printStackTrace();
        }
        Log.i("Thread_Msg", "VpnReadThread closed!");
    }

    private void recordKernelDelay(byte[] data) {
        int headerLength = PacketAttribute.IP_HEADER + PacketAttribute.UDP_HEADER;
        if (data.length < headerLength) {
            return;
        }

        byte[] realData = new byte[data.length - headerLength];
        Util.byteSpliter(data, headerLength, new byte[headerLength], realData);
        ByteBuffer buffer = ByteBuffer.wrap(realData);
        if (buffer.remaining() == TestData.length()) {
            TestData testData = new TestData(buffer);
            if (testData.getCRC() == 114514) {
                DelayCount.printDelay(
                        DelayCount.getNanoDelay(testData.getSendTime()),
                        DelayCount.Type.kernel
                );
            }
        }
    }

    private void updateServerAddress(byte[] data, Uplink uplink) {
        if (data.length < 20 || ((data[0] >> 4) & 0x0f) != 4) {
            return;
        }

        long address = ((long) (data[16] & 0xff) << 24)
                | ((long) (data[17] & 0xff) << 16)
                | ((long) (data[18] & 0xff) << 8)
                | (data[19] & 0xff);
        if (address == lastServerAddress) {
            return;
        }

        long now = SystemClock.elapsedRealtime();
        if (now - lastServerUpdateMs < 1000) {
            return;
        }
        lastServerAddress = address;
        lastServerUpdateMs = now;
        String serverAddress = (data[16] & 0xff) + "."
                + (data[17] & 0xff) + "."
                + (data[18] & 0xff) + "."
                + (data[19] & 0xff);
        uplink.serverAddr = serverAddress;
        ChartActivity.sendMsg(2, serverAddress);
        uplink.runPing();
    }
}
