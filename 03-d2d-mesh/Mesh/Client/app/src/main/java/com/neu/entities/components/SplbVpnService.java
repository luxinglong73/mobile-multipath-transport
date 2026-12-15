package com.neu.entities.components;

import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.VpnService;
import android.os.ParcelFileDescriptor;
import android.util.Log;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.acceleration.debug.Output;
import com.neu.entities.LinkMsg;
import com.neu.entities.MyClientSocket;
import com.neu.acceleration.thread.VpnReadRunnable;
import com.neu.acceleration.thread.VpnWriteRunnable;

import java.util.HashSet;
import java.util.Set;

public class SplbVpnService extends VpnService {
    private static final String TAG = "SplbVpnService";
    private static ParcelFileDescriptor vpnInterface = null;

    public static ParcelFileDescriptor getInterface() {
        return vpnInterface;
    }
    public static Set<String> packageNameList = new HashSet<>();
    Thread readThread;
    Thread writeThread;


    @Override
    public void onCreate() {
        super.onCreate();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        Log.i("Thread_Msg","start VPNService!");
        new Thread(()->{
            // 用来存放需要进行截取的程序
//                Set<String> packageNameList = new HashSet<>();
//                packageNameList.add("com.quark.browser");
//                packageNameList.add("net.techet.netanalyzerlite.an");

            Builder builder = new Builder();
            // 使用builder添加参数，利用establish()来创建接口
            builder.setSession("splbvpn") //VPN连接的名字
            .addAddress(LinkMsg.getInstance().getMappedIP(), 24)   //被拦截下的数据包，其源地址会被改为10.0.0.2
            .addDnsServer("114.114.114.114") //端口的DNS服务器地址
            .addRoute("0.0.0.0", 0); //匹配上的IP包
            builder.setBlocking(true);

            // 将自己从VPN程序中移除
            if(packageNameList.size()==0) {
                try {
                    builder.addDisallowedApplication(this.getPackageManager().getPackageInfo(this.getPackageName(), 0).packageName);
                } catch (PackageManager.NameNotFoundException e) {
                    e.printStackTrace();
                }
            }

            for(String packageName: packageNameList) { //根据链表中包名将对应的应用加入拦截列表
                if (packageName == null) continue;  // 跳过 null 值
                try {
                    builder.addAllowedApplication(packageName);
                    //如果拦截的是时延分解测试软件的包
                    if(packageName.equals("com.neu.testgame"))
                        Output.showKernelDelay=true;
                } catch (PackageManager.NameNotFoundException e) {
                    e.printStackTrace();
                }
            }
            vpnInterface = builder.establish();


            // protec保护与代理连接的socket不被截获
            if (!UplinkScheduler.getInstance().isD2dOnly()) {
                protect(MyClientSocket.getLteChannel().socket());
                protect(MyClientSocket.getWifiChannel().socket());
            }

            //等待vpnInterface赋值完成
            while(vpnInterface==null){};

            // 从tun读包的线程
            VpnReadRunnable readPacket = new VpnReadRunnable(vpnInterface);
            readThread = new Thread(readPacket);
            readThread.start();

            // 向tun写包的线程
            VpnWriteRunnable writePacket = new VpnWriteRunnable(vpnInterface);
            writeThread = new Thread(writePacket);
            writeThread.start();

        }).start();

        return super.onStartCommand(intent,flags,startId);
    }



    @Override
    public void onDestroy() {
        Log.d("vpnService","onDestroy");
        if (readThread!=null&&!readThread.isInterrupted())
            readThread.interrupt();
        if (writeThread!=null&&!writeThread.isInterrupted())
            writeThread.interrupt();
        super.onDestroy();
    }




    // packet转16进制用的
    private static final char[] HEX_CHAR = {'0', '1', '2', '3', '4', '5', '6',
            '7', '8', '9', 'a', 'b', 'c', 'd', 'e', 'f'};
    public static String toHexString(byte[] bytes) {
        StringBuilder sb = new StringBuilder();
        int num;
        for (byte b: bytes) {
            num = b < 0 ? 256+b : b;
            sb.append(HEX_CHAR[num/16]).append(HEX_CHAR[num % 16]);
            sb.append(' ');
        }
        return sb.toString();
    }
}
