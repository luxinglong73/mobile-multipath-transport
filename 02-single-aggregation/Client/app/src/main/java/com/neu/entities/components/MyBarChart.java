package com.neu.entities.components;

import android.graphics.Color;
import com.github.mikephil.charting.charts.BarChart;
import com.github.mikephil.charting.components.Description;
import com.github.mikephil.charting.components.LimitLine;
import com.github.mikephil.charting.components.XAxis;
import com.github.mikephil.charting.components.YAxis;
import com.github.mikephil.charting.data.*;
import com.neu.acceleration.DTrafficStats;

import java.util.ArrayList;
import java.util.List;

public class MyBarChart {

    public static BarChart mBarChart; //图表
    static List<BarEntry> wifiTxBytes = new ArrayList<>();
    static List<BarEntry> lteTxBytes = new ArrayList<>();

    static BarDataSet wifidataSet;
    static BarDataSet ltedataSet;
    public static int i=0;

    public static void init() {
        //其他配置
        Description description = new Description();
        description.setText("发送速率 B/s");
        mBarChart.setDescription(description);
        mBarChart.setData(getData());
        mBarChart.animateY(400);        //设置动画
        mBarChart.setDrawGridBackground(true);     //显示背景网格
        mBarChart.setDrawBorders(true);            //显示边框
        mBarChart.setAutoScaleMinMaxEnabled(true); //设置y轴自定缩放
        XAxis xAxis = mBarChart.getXAxis();
        xAxis.setDrawGridLines(false);
        xAxis.setAxisLineWidth(2);
        xAxis.setDrawLabels(false);                //x轴标签
        YAxis left = mBarChart.getAxisLeft();
        left.setAxisMinimum(0);                     //y轴最小值
        left.setSpaceMin(0);
        YAxis right = mBarChart.getAxisRight();
        right.setAxisMinimum(0);
//            setUnit(mBarChart);

    }

    public static void paint(){
        try {
            if (mBarChart.getBarData()!=null){
                if(wifidataSet.getEntryCount()>0)
                    wifidataSet.getEntryForIndex(0).setY(DTrafficStats.getWiFiSpeed());
                else
                    wifidataSet.addEntry(new BarEntry(0, DTrafficStats.getWiFiSpeed()));
                if(ltedataSet.getEntryCount()>0)
                    ltedataSet.getEntryForIndex(0).setY(DTrafficStats.getMobileSpeed());
                else
                    ltedataSet.addEntry(new BarEntry(1, DTrafficStats.getMobileSpeed()));
                i++;
                mBarChart.getBarData().notifyDataChanged();      //更新总数据
//                    mBarChart.invalidate();
                mBarChart.animateY(500);
            }
        } catch (RuntimeException e) {
            throw new RuntimeException();
        }
    }

    static BarData getData(){
        //wifi曲线
        wifidataSet = new BarDataSet(wifiTxBytes,"wifi");  //每个dataSet就是一条曲线
        wifidataSet.setColor(Color.rgb(244,0,0));
        wifidataSet.setDrawValues(true);
        //lte曲线
        ltedataSet = new BarDataSet(lteTxBytes,"lte");
        ltedataSet.setColor(Color.rgb(0,244,0));
        ltedataSet.setDrawValues(true);
        //总数据集
        return new BarData(wifidataSet,ltedataSet);
    }



    /**
     * 设置 BarChart 的横坐标和纵坐标单位，务必添加在 add entry 后面
     */
    public static void setUnit(BarChart chart) {
        BarData barData = chart.getData();
        if (barData != null) {
            // 这是横坐标的单位 limitLine X Unit
            // 注意这里 limit 高度设置要和 Chart 的高度匹配上
            LimitLine lmtLineXUnit = new LimitLine( (float) 0.01, "s");
            lmtLineXUnit.setLineWidth(10);
            lmtLineXUnit.setLineColor(Color.TRANSPARENT);
            lmtLineXUnit.setTextColor(Color.BLACK);
            lmtLineXUnit.setTextSize(10f);
            lmtLineXUnit.setLabelPosition(LimitLine.LimitLabelPosition.RIGHT_TOP);
            if (lmtLineXUnit.isDashedLineEnabled()) {
                lmtLineXUnit.enableDashedLine(1f, 3f, 0);
            } else {
                lmtLineXUnit.disableDashedLine();
            }

            //这是纵坐标的单位 limitLine Y Unit
            LimitLine lmtLineYUnit = new LimitLine(barData.getYMax() - (float) 0.01, "B/s");
            lmtLineYUnit.setLineWidth(0);
            lmtLineYUnit.setLineColor(Color.TRANSPARENT);
            lmtLineYUnit.setTextColor(Color.BLACK);
            lmtLineYUnit.setTextSize(10f);
            lmtLineYUnit.setLabelPosition(LimitLine.LimitLabelPosition.LEFT_BOTTOM);
            if (lmtLineYUnit.isDashedLineEnabled()) {
                lmtLineYUnit.enableDashedLine(1f, 3f, 0);
            } else {
                lmtLineYUnit.disableDashedLine();
            }
            YAxis leftAxis = chart.getAxisLeft();
            leftAxis.setDrawLimitLinesBehindData(false);
            // 绘图前先清除先前的限制线，防止叠加绘制
            leftAxis.removeAllLimitLines();
            // 添加限制线
            leftAxis.addLimitLine(lmtLineXUnit);
            leftAxis.addLimitLine(lmtLineYUnit);
        }
        chart.invalidate();
    }



}
