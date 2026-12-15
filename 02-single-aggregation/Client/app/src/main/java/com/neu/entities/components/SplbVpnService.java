package com.neu.entities.components;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.os.Build;
import android.util.Log;

import com.neu.acceleration.debug.Output;
import com.neu.acceleration.R;
import com.neu.entities.LinkMsg;
import com.neu.entities.MyClientSocket;
import com.neu.acceleration.thread.VpnReadRunnable;
import com.neu.acceleration.thread.VpnWriteRunnable;

import java.util.HashSet;
import java.util.Set;
import java.io.IOException;

public class SplbVpnService extends VpnService {
    private static final String TAG = "SplbVpnService";

    private static ParcelFileDescriptor vpnInterface = null;

    public static ParcelFileDescriptor getInterface() {
        return vpnInterface;
    }

    public static Set<String> packageNameList = new HashSet<>();
    Thread readThread;
    Thread writeThread;
    private boolean starting;
    private boolean destroyed;


    @Override
    public void onCreate() {
        super.onCreate();
        String channelId = "aggregate-vpn";
        Notification.Builder notification;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationManager manager = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            manager.createNotificationChannel(new NotificationChannel(
                    channelId, "聚合代理", NotificationManager.IMPORTANCE_LOW));
            notification = new Notification.Builder(this, channelId);
        } else {
            notification = new Notification.Builder(this);
        }
        startForeground(18881, notification.setSmallIcon(R.mipmap.icon)
                .setContentTitle("聚合代理正在运行").setOngoing(true).build());
    }

    @Override
    public synchronized int onStartCommand(Intent intent, int flags, int startId) {
        if (destroyed || starting || vpnInterface != null) return START_NOT_STICKY;
        starting = true;
        Log.i("Thread_Msg", "start VPNService!");
        new Thread(() -> {
            synchronized (SplbVpnService.this) {
            if (destroyed) { starting = false; return; }
            try {
            // 用来存放需要进行截取的程序
//                Set<String> packageNameList = new HashSet<>();
//                packageNameList.add("com.quark.browser");
//                packageNameList.add("net.techet.netanalyzerlite.an");

            Builder builder = new Builder();
            // 使用builder添加参数，利用establish()来创建接口
            builder.setSession("splbvpn") //VPN连接的名字
                    .addAddress(LinkMsg.getInstance().getMappedIP(), 24)   //被拦截下的数据包，其源地址会被改为10.0.0.2
                    .addDnsServer("114.114.114.114") //端口的DNS服务器地址
                    .addRoute("0.0.0.0", 0) //匹配上的IP
                    .setMtu(1320)
                    .setBlocking(true);

            // 将自己从VPN程序中移除
            if (packageNameList.size() == 0) {
                try {
                    builder.addDisallowedApplication(this.getPackageManager().getPackageInfo(this.getPackageName(), 0).packageName);
                } catch (PackageManager.NameNotFoundException e) {
                    e.printStackTrace();
                }
            }

            for (String packageName : packageNameList) { //根据链表中包名将对应的应用加入拦截列表
                try {
                    builder.addAllowedApplication(packageName);
                    //如果拦截的是时延分解测试软件的包
                    if (packageName.equals("com.neu.testgame"))
                        Output.showKernelDelay = true;
                } catch (PackageManager.NameNotFoundException e) {
                    e.printStackTrace();
                }
            }
            vpnInterface = builder.establish();
            if (vpnInterface == null) {
                Log.e(TAG, "VPN interface creation failed");
                stopSelf();
                return;
            }


            // protec保护与代理连接的socket不被截获
            if (!protect(MyClientSocket.getLteChannel().socket()) || !protect(MyClientSocket.getWifiChannel().socket()))
                throw new IllegalStateException("Cannot protect proxy sockets");

            // 从tun读包的线程
            VpnReadRunnable readPacket = new VpnReadRunnable(vpnInterface);
            readThread = new Thread(readPacket);
            readThread.start();

            // 向tun写包的线程
            VpnWriteRunnable writePacket = new VpnWriteRunnable(vpnInterface);
            writeThread = new Thread(writePacket);
            writeThread.start();
            } catch (RuntimeException e) {
                Log.e(TAG, "VPN setup failed", e);
                stopSelf();
            } finally {
                starting = false;
            }
            }
        }).start();

        return START_NOT_STICKY;
    }


    @Override
    public synchronized void onDestroy() {
        destroyed = true;
        Log.d("vpnService", "onDestroy");
        if (readThread != null && !readThread.isInterrupted())
            readThread.interrupt();
        if (writeThread != null && !writeThread.isInterrupted())
            writeThread.interrupt();
        if (vpnInterface != null) {
            try { vpnInterface.close(); } catch (IOException e) { Log.w(TAG, "VPN close failed", e); }
            vpnInterface = null;
        }
        com.neu.acceleration.controller.Uplink.getInstance().stop();
        com.neu.acceleration.controller.Downlink.getInstance().stop();
        stopForeground(true);
        super.onDestroy();
    }


    // packet转16进制用的
    private static final char[] HEX_CHAR = {'0', '1', '2', '3', '4', '5', '6',
            '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'};

    public static String toHexString(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        int num;
        for (byte b : bytes) {
            num = b < 0 ? 256 + b : b;
            sb.append(HEX_CHAR[num / 16]).append(HEX_CHAR[num % 16]);
            sb.append(' ');
        }
        return sb.toString();
    }
}
