package com.neu.acceleration.controller;

import android.content.Intent;
import android.util.Log;
import com.neu.entities.MyClientSocket;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.components.MainActivity;
import com.neu.entities.components.SplbVpnService;
import com.neu.entities.LinkMsg;
import com.neu.entities.components.LoadingDialog;

import java.io.IOException;
import java.net.SocketException;
import java.net.UnknownHostException;

public class AccController {
    /**
     * 预连接
     */
    public static void startLink(MainActivity mainActivity){
        //获取安卓id标识
        Uplink.getInstance().ANDROID_ID= MainActivity.getAndroidId(MainActivity.getContext()).getBytes();
        LoadingDialog dialog=new LoadingDialog(mainActivity);//加载对话框
        try {
            //弹出对话框
            dialog.show();
            //启动线程
            runLte();
            runWifi();
            //发送link包
            Uplink.getInstance().initLink(dialog);
        } catch (UnknownHostException | SocketException | InterruptedException e) {
            throw new RuntimeException(e);
        }
        Log.i("System_Msg","start linking Porxy!");
        //若无法连接，应该释放掉请求的网络（还没写）
    }

    /**
     * 开启加速
     */
    public static void startAcceleration(MainActivity mainActivity,Intent vpnIntent){
        //启动vpn服务进行数据截获,同时启动转发线程
        Log.i("System_Msg","启动vpn服务");
        mainActivity.startService(vpnIntent);
        Log.i("System_Msg","映射地址为："+LinkMsg.getInstance().getMappedIP());
        //跳转到Chart活动
        Intent chartIntent = new Intent(mainActivity, ChartActivity.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK|Intent.FLAG_ACTIVITY_NEW_TASK);
        chartIntent.putExtra("VpnIntent",vpnIntent);
        mainActivity.startActivity(chartIntent);
        Log.i("System_Msg","start acceleration!");
//        testThrow(500);

    }

    public static boolean isTestThrow=false;
    static void testThrow(long time){
        isTestThrow=true;
        new Thread(() -> {
            try {
                Thread.sleep(time);
            } catch (InterruptedException e) {
                throw new RuntimeException(e);
            }
            isTestThrow=false;
        }).start();
    }


    /**
     * 停止加速
     */
    public static void stopAcceleration(ChartActivity chartActivity, Intent vpnIntent){
        Uplink.getInstance().stop(); //关闭上行线程与ping线程
        Downlink.getInstance().stop(); //关闭下行线程
        MyClientSocket.closeChannels();
        LinkMsg.getInstance().refresh(); //重置连接信息
        MyClientSocket.isLteReady=false;
        MyClientSocket.isWifiReady=false;
        //关闭VpnService
        try {
            if(SplbVpnService.getInterface()!=null)
                SplbVpnService.getInterface().close();
        } catch (IOException e) {
            e.printStackTrace();
        }
        chartActivity.stopService(vpnIntent);
        Log.i("System_Msg","stop acceleration!");
    }

    /**
     * wifi与蜂窝的开启关闭
     */
    public static void runWifi() throws SocketException, UnknownHostException, InterruptedException {
        Uplink.getInstance().runWifi();
        Downlink.getInstance().runWifi();
        Log.i("System_Msg","run Wifi transport!");
    }
    public static void runLte() throws SocketException, UnknownHostException, InterruptedException {
        Uplink.getInstance().runLte();
        Downlink.getInstance().runLte();
        Log.i("System_Msg","run LTE transport!");
    }
    public static void stopWifi() throws SocketException, UnknownHostException, InterruptedException {
        Uplink.getInstance().stopWifi();
        Downlink.getInstance().stopWifi();
        NetworkManager.releaseWifi(); //释放wifi网络请求
        Log.i("System_Msg","stop Wifi transport!");
    }
    public static void stopLte() throws SocketException, UnknownHostException, InterruptedException {
        Uplink.getInstance().stopLte();
        Downlink.getInstance().stopLte();
        NetworkManager.releaseLTE(); //释放lte网络请求
        Log.i("System_Msg","stop LTE transport!");
    }



}
