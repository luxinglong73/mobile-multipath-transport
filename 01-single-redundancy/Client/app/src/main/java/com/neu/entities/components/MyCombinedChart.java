package com.neu.entities.components;

import android.graphics.Color;
import com.github.mikephil.charting.charts.CombinedChart;
import com.github.mikephil.charting.components.*;
import com.github.mikephil.charting.data.*;
import com.neu.acceleration.DTrafficStats;
import com.neu.acceleration.controller.NetworkManager;
import com.neu.entities.LinkMsg;

import java.util.ArrayList;
import java.util.List;

public class MyCombinedChart {

    public static CombinedChart mChart; //图表
    static CombinedData mData; //图表中数据的集合
    static LineData mLineData;  //折线图中数据的集合
    static BarData mBarData;    //柱状图中数据的集合
    static LineDataSet wifiDelaySet;
    static LineDataSet lteDelaySet;
    static LineDataSet dualDelaySet;
    static BarDataSet wifiSpeedSet;
    static BarDataSet lteSpeedSet;
    public static int i=0;

    public static void init() {
        mData=new CombinedData();
        mData.setData(getLineData());
        mData.setData(getBarData());
        mChart.setDrawOrder(new CombinedChart.DrawOrder[]{
                CombinedChart.DrawOrder.LINE,
                CombinedChart.DrawOrder.BAR
        });
        mChart.setData(mData);
//        //背景色
//        mChart.setBackgroundColor(Color.WHITE);
//        //不绘制绘图区后面的背景矩形、柱状图阴影、柱状图高亮显示
//        mChart.setDrawGridBackground(false);
//        mChart.setDrawBarShadow(false);
//        mChart.setHighlightFullBarEnabled(false);
//        //不显示边界
//        mChart.setDrawBorders(false);
//        //禁止缩放、允许拖动减速、可滑动
//        mChart.setScaleEnabled(false);
//        mChart.setDragDecelerationEnabled(true);
//        mChart.setDragEnabled(true);
//
//        //x轴边距
//        mChart.setExtraBottomOffset(10f);
//        mChart.setExtraTopOffset(5f);
//        mChart.setExtraLeftOffset(8f);
//
//        //图例说明-设置自动换行/方向和对齐方式
//        Legend legend = mChart.getLegend();
//        legend.setWordWrapEnabled(false);
//        legend.setOrientation(Legend.LegendOrientation.HORIZONTAL);
//        legend.setVerticalAlignment(Legend.LegendVerticalAlignment.BOTTOM);
//        legend.setHorizontalAlignment(Legend.LegendHorizontalAlignment.CENTER);
//        //改变图例颜色
//        List<LegendEntry> entries = new ArrayList<>();
//        entries.add(new LegendEntry("均价", Legend.LegendForm.SQUARE, 11f, 0f, null, Color.BLUE));
//        entries.add(new LegendEntry("交易量", Legend.LegendForm.SQUARE, 11f, 0f, null, Color.parseColor("#6E375BD3")));
//        legend.setCustom(entries);
//        //是否画在图表里
//        legend.setDrawInside(false);
//
//
//        //Y轴
//        //是否绘制网格线
//        YAxis rightAxis=mChart.getAxisRight();
//        rightAxis.setDrawGridLines(false);
//        rightAxis.setEnabled(true);
//        rightAxis.setAxisMinimum(0f);
//        YAxis leftAxis=mChart.getAxisLeft();
//        leftAxis.setDrawGridLines(true);
//        leftAxis.setGridColor(Color.parseColor("#6E375BD3"));
//        //竖线的显示样式为虚线，设置虚线段的长度与线之间的距离
//        leftAxis.enableGridDashedLine(3,2,100);
//        leftAxis.setDrawAxisLine(true);
//        //X轴
//        XAxis xAxis=mChart.getXAxis();
//        xAxis.setDrawGridLines(false);
//        xAxis.setDrawAxisLine(true);
//        xAxis.setPosition(XAxis.XAxisPosition.BOTTOM);
//        xAxis.setTextSize(8);
//        //绘制标签
//        xAxis.setDrawLabels(true);
//
//        mChart.invalidate();

//        //描述
//        Description description = new Description();
//        description.setText("发送速率 B/s");
//        mChart.setDescription(description);
//        mChart.setDrawGridBackground(true);     //显示背景网格
//        mChart.setDrawBorders(true);            //显示边框
////        mChart.setAutoScaleMinMaxEnabled(true); //设置y轴自定缩放
//        mChart.getLegend().setXEntrySpace(50);
//        //x轴
//        XAxis xAxis = mChart.getXAxis();
//        xAxis.setDrawGridLines(false);
//        xAxis.setAxisLineWidth(2);
//        xAxis.setDrawLabels(true);                //x轴标签
//        YAxis left = mChart.getAxisLeft();
//        left.setAxisMinimum(0);                     //y轴最小值
//        left.setSpaceMin(0);
//        left.setDrawLabels(true);
//        YAxis right = mChart.getAxisRight();
//        right.setAxisMinimum(0);
//        right.setAxisMinimum(0);
//        right.setSpaceMin(0);
    }

    public static void paint(){
        float wifiDelay= LinkMsg.getInstance().getWifiDelay();
        float lteDelay=LinkMsg.getInstance().getLteDelay();
        float dual_Delay =lteDelay==0 ? wifiDelay : Math.min(wifiDelay, lteDelay);
        final long wiFiSpeed = DTrafficStats.getWiFiSpeed();
        final long mobileSpeed = DTrafficStats.getMobileSpeed();
        //蜂窝不连续折线的实现
        if (NetworkManager.isLTEConnect()){
            if (lteDelaySet ==null){
                lteDelaySet = new LineDataSet(new ArrayList<>(),"lte");
                lteDelaySet.setColor(Color.rgb(0,244,0));
                lteDelaySet.setMode(LineDataSet.Mode.HORIZONTAL_BEZIER);
                lteDelaySet.setDrawValues(true);
                mLineData.addDataSet(lteDelaySet);
            }
        }
        else{
            lteDelaySet =null;
        }

        wifiDelaySet.addEntry(new Entry(i, wifiDelay));
        if (lteDelaySet !=null)
            lteDelaySet.addEntry(new Entry(i, lteDelay));
        dualDelaySet.addEntry(new Entry(i, dual_Delay));
        wifiSpeedSet.addEntry(new BarEntry(i, (long)(100*Math.random())));
        lteSpeedSet.addEntry(new BarEntry(i, (long)(100*Math.random())));
        i++;
        mLineData.notifyDataChanged();
        mBarData.notifyDataChanged();
        mData.notifyDataChanged();
//        mChart.notifyDataSetChanged();      //更新数据
        mChart.invalidate();
//        mChart.animateY(500);               //更新曲线
//        mChart.setVisibleXRangeMaximum(10);
//        mChart.moveViewToX(mChart.getLineData().getEntryCount());

    }

    static LineData getLineData(){
        //wifi曲线
        wifiDelaySet = new LineDataSet(new ArrayList<>(),"wifi");  //每个dataSet就是一条曲线
        wifiDelaySet.setColor(Color.rgb(244,0,0));
        wifiDelaySet.setMode(LineDataSet.Mode.CUBIC_BEZIER);
        wifiDelaySet.setDrawValues(true);
        //lte曲线
        lteDelaySet = new LineDataSet(new ArrayList<>(),"lte");
        lteDelaySet.setColor(Color.rgb(0,244,0));
        lteDelaySet.setMode(LineDataSet.Mode.CUBIC_BEZIER);
        lteDelaySet.setDrawValues(true);
        //双路曲线
        dualDelaySet = new LineDataSet(new ArrayList<>(),"dual");
        dualDelaySet.setColor(Color.rgb(0,0,244));
        dualDelaySet.setMode(LineDataSet.Mode.HORIZONTAL_BEZIER);
        dualDelaySet.setDrawValues(true);
        //总数据集
        mLineData = new LineData();
        mLineData.addDataSet(wifiDelaySet);
        mLineData.addDataSet(lteDelaySet);
        mLineData.addDataSet(dualDelaySet);
        return mLineData;
    }
    static BarData getBarData(){
        //wifi曲线
        wifiSpeedSet = new BarDataSet(new ArrayList<>(),"wifi1");  //每个dataSet就是一条曲线
        wifiSpeedSet.setColor(Color.rgb(255,255,0));
        wifiSpeedSet.setDrawValues(true);
        //lte曲线
        lteSpeedSet = new BarDataSet(new ArrayList<>(),"lte1");
        lteSpeedSet.setColor(Color.rgb(0,255,255));
        lteSpeedSet.setDrawValues(true);
        //总数据集
        mBarData = new BarData();
        mBarData.addDataSet(wifiSpeedSet);
//        mBarData.addDataSet(lteSpeedSet);
        return mBarData;
    }


}
