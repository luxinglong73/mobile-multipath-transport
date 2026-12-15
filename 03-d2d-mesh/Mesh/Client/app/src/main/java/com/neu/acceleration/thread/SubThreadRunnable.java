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
    private final ChartActivity chartActivity;

    // 常量定义
    private static final long UPDATE_INTERVAL_MS = 500;
    private static final long CHART_UPDATE_INTERVAL_MS = 1000;

    public SubThreadRunnable(ChartActivity chartActivity) {
        this.chartActivity = chartActivity;
    }

    @Override
    public void run() {
        Log.i("Thread_Msg", "running subThread!!");

        // 缓存 LinkMsg 引用，避免重复调用 getInstance()
        LinkMsg linkMsg = LinkMsg.getInstance();

        long lastChartUpdate = 0;
        float lastWifiDelay = -1;
        float lastLteDelay = -1;
        int lastRssi = Integer.MIN_VALUE;

        try {
            while (!Thread.currentThread().isInterrupted()) {
                // 批量获取数据，减少方法调用
                float wifiDelay = linkMsg.getWifiDelay();
                float lteDelay = linkMsg.getLteDelay();
                float pingDelay = linkMsg.getPingDelay();
                int rssi = chartActivity.getWifiRssi();  // 只调用一次

                long now = System.currentTimeMillis();

                // 1秒更新一次图表和统计数据
                if (now - lastChartUpdate > CHART_UPDATE_INTERVAL_MS) {
                    lastChartUpdate = now;  // 立即更新时间戳，避免逻辑错误

                    // 更新数据包统计
                    ChartActivity.sendMsg(13, "wifi接收数据包数量=" + DownlinkRecvRunnable.wifiCountPkg + "\n" +
                            "蜂窝接收数据包数量=" + DownlinkRecvRunnable.lteCountPkg + "\n" +
                            "wifi接收数据包速度=" + SequenceSortRecv.getMyWIFISpeed() / 125000.0 +
                            "\n蜂窝接收数据速度=" + SequenceSortRecv.getMyLTESpeed() / 125000.0);

                    // 更新折线图
                    DelayLineChart.paint();
                    TrafficLineChart.paint();

                    // 更新延迟和丢包统计
                    if (pingDelay != 0) {
                        linkMsg.getFormerCount().add(pingDelay);
                        linkMsg.getLatterCount().add(linkMsg.getAccDelay());
                        linkMsg.getWifiLoss().add(Util.getWifiLossRate(100));
                        linkMsg.getTotalLoss().add(Util.getLossRate(100));

                        ChartActivity.sendMsg(7, "前：" + formatFloat((float) linkMsg.getFormerCount().getAvg()));
                        ChartActivity.sendMsg(8, "后：" + formatFloat((float) linkMsg.getLatterCount().getAvg()));
                        ChartActivity.sendMsg(9, "wifi：" + formatPercent((float) linkMsg.getWifiLoss().getTotalAvg()));
                        ChartActivity.sendMsg(10, "dual：" + formatPercent((float) linkMsg.getTotalLoss().getTotalAvg()));
                    }
                }

                // 只在延迟值变化时更新显示，减少 UI 消息
                if (wifiDelay != lastWifiDelay || lteDelay != lastLteDelay) {
                    lastWifiDelay = wifiDelay;
                    lastLteDelay = lteDelay;
                    float dualDelay = lteDelay == 0 ? wifiDelay : Math.min(wifiDelay, lteDelay);
                    ChartActivity.sendMsg(12, "wifi时延:" + formatFloat(wifiDelay) +
                            "ms, 蜂窝:" + formatFloat(lteDelay) +
                            "ms, 双路:" + formatFloat(dualDelay) + " ms");
                }

                // 只在 RSSI 变化时更新显示
                if (rssi != lastRssi) {
                    lastRssi = rssi;
                    ChartActivity.sendMsg(6, "信号强度：" + rssi);
                }

                // 网络调度（使用缓存的 rssi 值）
                NetworkScheduling.rssiSchedule(rssi);
                NetworkScheduling.doSchedule("wifi");

                Thread.sleep(UPDATE_INTERVAL_MS);
            }
        } catch (InterruptedException e) {
            e.printStackTrace();
            Thread.currentThread().interrupt();
        }

        Log.i("Thread_Msg", "stop subThread");
    }

    /**
     * 格式化浮点数，保留2位小数
     */
    private String formatFloat(float value) {
        return String.format(Locale.CHINA, "%.2f", value);
    }

    /**
     * 格式化百分比，保留2位小数
     */
    private String formatPercent(float value) {
        return String.format(Locale.CHINA, "%.2f", 100 * value) + "%";
    }
}
