package com.neu.entities.components;

import android.graphics.Color;
import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.components.Description;
import com.github.mikephil.charting.components.XAxis;
import com.github.mikephil.charting.components.YAxis;
import com.github.mikephil.charting.data.*;
import com.neu.acceleration.DTrafficStats;

import java.util.ArrayList;
import java.util.List;

public class TrafficLineChart {
    public static LineChart mChart; //图表
    static List<Entry> data = new ArrayList<>();
    static List<Entry> data2 = new ArrayList<>();
    static LineDataSet wifiSet;
    static LineDataSet lteSet;
    static LineData mLineData; //图表中数据的集合
    public static int i=0;

    public static void init() {
        init(false);
    }

    public static void initRelay() {
        init(true);
    }

    private static void init(boolean relayMode) {
        data.clear();
        data2.clear();
        i = 0;
        //wifi曲线
        wifiSet = new LineDataSet(data, relayMode ? "D2D 下行回传" : "wifi流量");
        wifiSet.setColor(Color.rgb(0,100,0));
        wifiSet.setMode(LineDataSet.Mode.HORIZONTAL_BEZIER);
        wifiSet.setDrawValues(true);
        //lte曲线
        lteSet = new LineDataSet(data2, relayMode ? "LTE 上行转发" : "蜂窝流量");
        lteSet.setColor(Color.rgb(255,165,0));
        lteSet.setMode(LineDataSet.Mode.CUBIC_BEZIER);
        lteSet.setDrawValues(true);
        //总数据集
        mLineData = new LineData();
        mLineData.addDataSet(wifiSet);
        mLineData.addDataSet(lteSet);
//        //其他配置
        Description description = new Description();
        description.setText(relayMode ? "实时中继速率 B/s" : "流量 B/s");
        mChart.setDescription(description);
        mChart.setData(mLineData);
        mChart.setDrawGridBackground(true);     //显示背景网格
        mChart.setDrawBorders(true);            //显示边框
        mChart.setAutoScaleMinMaxEnabled(true); //设置y轴自定缩放
        mChart.getLegend().setXEntrySpace(50);
        XAxis xAxis = mChart.getXAxis();
        xAxis.setDrawGridLines(false);
        xAxis.setAxisLineWidth(2);
        xAxis.setDrawLabels(true);
        YAxis left = mChart.getAxisLeft();
        left.setAxisMinimum(0);                     //y轴最小值为0
        left.setSpaceMin(0);
        left.setDrawLabels(true);
        YAxis right = mChart.getAxisRight();
        right.setEnabled(false);
    }


    public static void paint(){
        float wiFiSpeed= DTrafficStats.getMyWIFISpeed();
        float lteSpeed=DTrafficStats.getMyLTESpeed();
        wifiSet.addEntry(new Entry(i, wiFiSpeed));
        lteSet.addEntry(new Entry(i, lteSpeed));
        i++;
        mLineData.notifyDataChanged();      //更新总数据
        mChart.notifyDataSetChanged(); //更新曲线
        mChart.setVisibleXRangeMaximum(10);
        mChart.moveViewToX(mLineData.getEntryCount());
    }

    public static void paintRelay(float uplinkBytesPerSecond, float downlinkBytesPerSecond) {
        if (mChart == null || mLineData == null || wifiSet == null || lteSet == null) {
            return;
        }
        wifiSet.addEntry(new Entry(i, Math.max(0f, downlinkBytesPerSecond)));
        lteSet.addEntry(new Entry(i, Math.max(0f, uplinkBytesPerSecond)));
        i++;
        mLineData.notifyDataChanged();
        mChart.notifyDataSetChanged();
        mChart.setVisibleXRangeMaximum(10);
        mChart.moveViewToX(mLineData.getEntryCount());
    }

}
