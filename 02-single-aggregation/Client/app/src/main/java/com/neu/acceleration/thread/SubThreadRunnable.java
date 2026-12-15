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
                float wifiDelay=LinkMsg.getInstance().getFreshWifiDelay();
                float lteDelay=LinkMsg.getInstance().getFreshLteDelay();
                float dual_Delay =com.neu.entities.RttSample.minimum(wifiDelay,lteDelay);
                //一秒更新一次的逻辑
                if (System.currentTimeMillis()-time_count>1000){
                    //更新折线图
                    chartActivity.runOnUiThread(() -> {
                        DelayLineChart.paint();
                        TrafficLineChart.paint();
                    });
                    time_count=System.currentTimeMillis();
                    ChartActivity.sendMsg(13,"下行仅蜂窝：Wi-Fi收到="+DownlinkRecvRunnable.wifiCountPkg
                            +", 蜂窝收到="+DownlinkRecvRunnable.lteCountPkg
                            +", 蜂窝下行 B/s="+DownlinkRecvRunnable.getLteSpeed());
                }
                //更新传输段时延
                ChartActivity.sendMsg(12,"Wi-Fi ACK RTT: "+com.neu.entities.RttSample.display(wifiDelay)
                        +", 蜂窝: "+com.neu.entities.RttSample.display(lteDelay)
                        +", 较小值(估计): "+com.neu.entities.RttSample.display(dual_Delay));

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
