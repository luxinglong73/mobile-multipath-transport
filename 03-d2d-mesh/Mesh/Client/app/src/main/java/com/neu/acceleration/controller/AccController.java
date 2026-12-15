package com.neu.acceleration.controller;

import android.content.Intent;
import android.util.Log;
import com.neu.acceleration.d2d.D2dSessionController;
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
        // Freeze the UI method selection for this experiment session. Later
        // spinner changes only affect the next start after Stop.
        ExperimentMethodManager.Method selected = ExperimentMethodManager.get();
        UplinkScheduler.Algorithm algorithm = ExperimentMethodManager.algorithm(selected);
        UplinkScheduler.getInstance().setAlgorithm(algorithm);
        D2dSessionController d2dSession = D2dSessionController.getInstance();
        if (d2dSession.isConfigured() && d2dSession.isBeneficiary()) {
            // Stop clears scheduler counters and lane flags. Restore the still
            // active D2D session before starting the next comparison run.
            d2dSession.applyInitialPolicy();
        }
        //获取安卓id标识
        Uplink.getInstance().ANDROID_ID= MainActivity.getAndroidId(MainActivity.getContext()).getBytes();
        LoadingDialog dialog=new LoadingDialog(mainActivity);//加载对话框
        try {
            //弹出对话框
            dialog.show();
            //启动线程
            if (!UplinkScheduler.getInstance().isD2dOnly()) {
                runLte();
                if (!d2dSession.isConfigured() || !d2dSession.isBeneficiary()) {
                    runWifi();
                }
            }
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
        Uplink.getInstance().startMrttProbes();
        Log.i("System_Msg","映射地址为："+LinkMsg.getInstance().getMappedIP());
        //跳转到Chart活动
        Intent chartIntent = new Intent(mainActivity, ChartActivity.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK|Intent.FLAG_ACTIVITY_NEW_TASK);
        chartIntent.putExtra("VpnIntent",vpnIntent);
        mainActivity.startActivity(chartIntent);
        Log.i("System_Msg","start acceleration!");
//        testThrow(500);

    }

    public static void startRelayOnly() {
        Uplink.getInstance().ANDROID_ID = MainActivity.getAndroidId(MainActivity.getContext()).getBytes();
        UplinkScheduler.getInstance().setMode(UplinkScheduler.Mode.AUTO);
        UplinkScheduler.getInstance().setD2dEnabled(false);
        UplinkScheduler.getInstance().setD2d2Enabled(false);
        Downlink.getInstance().setRelayOnly(true);
        Downlink.getInstance().setAuxiliaryDevice(true);
        try {
            runLte();
            Log.i("System_Msg", "start relay-only LTE transport");
        } catch (UnknownHostException | SocketException | InterruptedException e) {
            throw new RuntimeException(e);
        }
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
        Uplink.getInstance().clearQueues();
        Downlink.getInstance().stop(); //关闭下行线程
        LinkMsg.getInstance().refresh(); //重置连接信息
        Downlink.getInstance().setRelayOnly(false);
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
