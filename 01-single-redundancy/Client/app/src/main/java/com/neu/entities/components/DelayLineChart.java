package com.neu.entities.components;

import android.graphics.Color;
import com.github.mikephil.charting.charts.LineChart;
import com.github.mikephil.charting.components.Description;
import com.github.mikephil.charting.components.XAxis;
import com.github.mikephil.charting.components.YAxis;
import com.github.mikephil.charting.data.Entry;
import com.github.mikephil.charting.data.LineData;
import com.github.mikephil.charting.data.LineDataSet;
import com.neu.acceleration.controller.NetworkManager;
import com.neu.entities.LinkMsg;

import java.util.ArrayList;
import java.util.List;

public class DelayLineChart {
    public static LineChart mLineChart; //图表
    static List<Entry> data = new ArrayList<>();
    static List<Entry> data2 = new ArrayList<>();
    static List<Entry> data3 = new ArrayList<>();
    static LineDataSet wifiSet;
    static LineDataSet lteSet;
    static LineDataSet dualSet;
    static LineData mLineData; //图表中数据的集合
    static Thread paint;
    public static int i=0;

    public static void init() {
        //wifi曲线
        wifiSet = new LineDataSet(data,"wifi");  //每个dataSet就是一条曲线
        wifiSet.setColor(Color.rgb(244,0,0));
        wifiSet.setMode(LineDataSet.Mode.CUBIC_BEZIER);
        wifiSet.setDrawValues(true);
        //lte曲线
        lteSet = new LineDataSet(data2,"蜂窝");
        lteSet.setColor(Color.rgb(0,244,0));
        lteSet.setMode(LineDataSet.Mode.CUBIC_BEZIER);
        lteSet.setDrawValues(true);
        //双路曲线
        dualSet = new LineDataSet(data3,"双路");
        dualSet.setColor(Color.rgb(0,0,244));
        dualSet.setMode(LineDataSet.Mode.HORIZONTAL_BEZIER);
        dualSet.setDrawValues(true);
        //总数据集
        mLineData = new LineData();
        mLineData.addDataSet(wifiSet);
        mLineData.addDataSet(lteSet);
        mLineData.addDataSet(dualSet);
//        //其他配置
        Description description = new Description();
        description.setText("时延 ms");
        mLineChart.setDescription(description);
        mLineChart.setData(mLineData);
        mLineChart.setDrawGridBackground(true);     //显示背景网格
        mLineChart.setDrawBorders(true);            //显示边框
        mLineChart.setAutoScaleMinMaxEnabled(true); //设置y轴自定缩放
        mLineChart.getLegend().setXEntrySpace(50);
        XAxis xAxis = mLineChart.getXAxis();
        xAxis.setDrawGridLines(false);
        xAxis.setAxisLineWidth(2);
        xAxis.setDrawLabels(true);
        YAxis left = mLineChart.getAxisLeft();
        left.setAxisMinimum(0);                     //y轴最小值为0
        left.setSpaceMin(0);
        left.setDrawLabels(true);
        YAxis right = mLineChart.getAxisRight();
        right.setEnabled(false);
    }


    public static void paint(){
        float wifiDelay= LinkMsg.getInstance().getWifiDelay();
        float lteDelay=LinkMsg.getInstance().getLteDelay();
        float dual_Delay;
        if (wifiDelay==0 || lteDelay==0)
            dual_Delay =lteDelay==0 ? wifiDelay : lteDelay;
        else
            dual_Delay=Math.min(wifiDelay, lteDelay);
//        float dual_Delay =lteDelay==0 ? wifiDelay : Math.min(wifiDelay, lteDelay);

        if (NetworkManager.isLTEConnect()){
            if (lteSet ==null){
                lteSet = new LineDataSet(new ArrayList<>(),"lte");
                lteSet.setColor(Color.rgb(0,244,0));
                lteSet.setMode(LineDataSet.Mode.HORIZONTAL_BEZIER);
                lteSet.setDrawValues(true);
                mLineData.addDataSet(lteSet);
            }
        }
        else{
//            mLineData.removeDataSet(lteSet);
            lteSet =null;
        }

        wifiSet.addEntry(new Entry(i, wifiDelay));
        if (lteSet !=null)
            lteSet.addEntry(new Entry(i, lteDelay));
        dualSet.addEntry(new Entry(i, dual_Delay));
        i++;
        mLineData.notifyDataChanged();      //更新总数据
        mLineChart.notifyDataSetChanged(); //更新曲线
        mLineChart.setVisibleXRangeMaximum(10);
        mLineChart.moveViewToX(mLineData.getEntryCount());
    }

}
