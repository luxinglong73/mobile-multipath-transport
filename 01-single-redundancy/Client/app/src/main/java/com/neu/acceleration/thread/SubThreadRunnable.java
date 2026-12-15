package com.neu.acceleration.thread;

import android.util.Log;
import com.neu.acceleration.controller.NetworkScheduling;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.LinkMsg;
import com.neu.entities.components.TrafficLineChart;
import com.neu.entities.components.DelayLineChart;
import com.neu.utils.Util;

import java.util.Locale;

public class SubThreadRunnable implements Runnable {
    ChartActivity chartActivity;

    public SubThreadRunnable(ChartActivity chartActivity){
        this.chartActivity=chartActivity;
    }


    @Override
    public void run() {
        try {
            Log.i("Thread_Msg","running  subThread!!" );
            long time_count=0;
            while (!Thread.currentThread().isInterrupted()) {
                float wifiDelay=LinkMsg.getInstance().getWifiDelay();
                float lteDelay=LinkMsg.getInstance().getLteDelay();
                float dual_Delay =lteDelay==0 ? wifiDelay : Math.min(wifiDelay, lteDelay);
                //一秒更新一次的逻辑
                if (System.currentTimeMillis()-time_count>1000){
                    //更新折线图
                    DelayLineChart.paint();
                    TrafficLineChart.paint();
                    if (LinkMsg.getInstance().getPingDelay()!=0){
                        LinkMsg.getInstance().getFormerCount().add(LinkMsg.getInstance().getPingDelay());
                        LinkMsg.getInstance().getLatterCount().add(LinkMsg.getInstance().getAccDelay());
                        LinkMsg.getInstance().getWifiLoss().add(Util.getWifiLossRate(100));
                        LinkMsg.getInstance().getTotalLoss().add(Util.getLossRate(100));
                        ChartActivity.sendMsg(7,"前："+String.format(Locale.CHINA,"%.2f",LinkMsg.getInstance().getFormerCount().getAvg()));
                        ChartActivity.sendMsg(8,"后："+String.format(Locale.CHINA,"%.2f",LinkMsg.getInstance().getLatterCount().getAvg()));
                        ChartActivity.sendMsg(9,"wifi："+String.format(Locale.CHINA,"%.2f",100*LinkMsg.getInstance().getWifiLoss().getTotalAvg())+"%");
                        ChartActivity.sendMsg(10,"dual："+String.format(Locale.CHINA,"%.2f",100*LinkMsg.getInstance().getTotalLoss().getTotalAvg())+"%");
                        time_count=System.currentTimeMillis();
//                        System.out.println("Util.isWifiConnected(): "+Util.isWifiConnected());
//                        System.out.println("NetworkManager.isWifiConnected(): "+NetworkManager.isWifiConnected());
                    }
//                    ChartActivity.sendMsg(11," ");      //柱状图的动画更新只能在主线程完成
                }
                //更新传输段时延
                ChartActivity.sendMsg(12,"wifi时延:"+String.format(Locale.CHINA,"%.2f",wifiDelay)
                        + "ms, 蜂窝:"+String.format(Locale.CHINA,"%.2f",lteDelay)
                        + "ms, 双路:"+String.format(Locale.CHINA,"%.2f",dual_Delay)+" ms");

                //获得wifi信号强度并判断好坏
                ChartActivity.sendMsg(6,"信号强度："+chartActivity.getWifiRssi());
                NetworkScheduling.rssiSchedule(chartActivity.getWifiRssi());
                //动态调度
                NetworkScheduling.doSchedule("wifi");
                //500ms为一个周期
                Thread.sleep(500);
            }
            Log.i("Thread_Msg","stop subThread");
        } catch (InterruptedException e) {
            e.printStackTrace();
            Thread.currentThread().interrupt();
        }
    }

}
