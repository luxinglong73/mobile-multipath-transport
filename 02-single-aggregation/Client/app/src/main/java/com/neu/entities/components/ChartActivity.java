package com.neu.entities.components;

import android.content.Intent;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Message;
import android.util.Log;
import android.view.KeyEvent;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import com.github.mikephil.charting.charts.LineChart;
import com.neu.acceleration.controller.AccController;
import com.neu.acceleration.thread.SubThreadRunnable;
import com.neu.acceleration.R;
import com.neu.entities.LinkMsg;
import com.neu.entities.node.ProxyServer;

import java.lang.ref.WeakReference;
import java.net.SocketException;
import java.net.UnknownHostException;

public class ChartActivity extends AppCompatActivity {

    private TextView ipText;
    private TextView serverText;
    private TextView textDelay_latter;
    private TextView textDelay_former;
    private TextView textDst;
    private TextView textDelay_wifi;
    private  TextView textStatus;
    private  TextView textLossRate;
    private  TextView textRssi;
    private TextView textTxDelay;   //三时延对比
    private  TextView textAvgDelay_f;   //加速前平均时延
    private  TextView textAvgDelay_l;   //加速后平均时延
    private  TextView textAvgLoss_wifi; //wifi平均丢包
    private  TextView textAvgLoss_dual; //双路平均丢包
    private  TextView dataRecord; //双路平均丢包
    static MyChartHandler myChartHandler;
    private static class MyChartHandler extends Handler {
        //弱引用，在垃圾回收时，被回收
        private final WeakReference<ChartActivity> mactivity;
        MyChartHandler(ChartActivity activity){
            mactivity=new WeakReference<ChartActivity>(activity);
        }
        @Override
        public void handleMessage(Message msg){
            super.handleMessage(msg);
            ChartActivity activity = mactivity.get();
            switch (msg.what) {
                case 0:
                    activity.textDelay_latter.setText((String)msg.obj);
                    break;
                case 1:
                    activity.textDelay_former.setText((String)msg.obj);
                    break;
                case 2:
                    activity.textDst.setText((String)msg.obj);
                    break;
                case 3:
                    activity.textDelay_wifi.setText((String)msg.obj);
                    break;
                case 4:
                    activity.textStatus.setText((String)msg.obj);
                    break;
                case 5:
                    activity.textLossRate.setText((String)msg.obj);
                    break;
                case 6:
                    activity.textRssi.setText((String)msg.obj);
                    break;
                case 7:
                    activity.textAvgDelay_f.setText((String)msg.obj);
                    break;
                case 8:
                    activity.textAvgDelay_l.setText((String)msg.obj);
                    break;
                case 9:
                    activity.textAvgLoss_wifi.setText((String)msg.obj);
                    break;
                case 10:
                    activity.textAvgLoss_dual.setText((String)msg.obj);
                    break;
                case 11:
//                    MyChart.paint();
                    break;
                case 12:
                    activity.textTxDelay.setText((String)msg.obj);
                    break;
                case 13:
                    activity.dataRecord.setText((String)msg.obj);
                    break;
                default:
                    Log.e("ChartActivity","Handler error");
            }
        }
    }
    public static void sendMsg(int what,Object obj){
        if (myChartHandler !=null){
//            Handler handler= myChartHandler;
            Message msg = Message.obtain();
            msg.what = what;
            msg.obj = obj;
            myChartHandler.sendMessage(msg); //传递信息给Chart
        }
    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_chart);
        Intent intent=getIntent();
        //文本
        initText();

        //组合图
//        MyCombinedChart.mChart = (CombinedChart) findViewById(R.id.trafficChart);
//        MyCombinedChart.init();
//        MyCombinedChart.paint();
        //柱状图
//        MyBarChart.mBarChart=(BarChart) findViewById(R.id.mBarChart);
//        MyBarChart.init();
//        MyBarChart.paint();

        //折线图
        DelayLineChart.mLineChart = (LineChart) findViewById(R.id.mLineChart);
        DelayLineChart.init();
        DelayLineChart.paint();
        //流量折线图
        TrafficLineChart.mChart = (LineChart) findViewById(R.id.trafficChart);
        TrafficLineChart.init();
        TrafficLineChart.paint();
        //启动子处理线程
        try {
            runSubThread();
        } catch (UnknownHostException | SocketException | InterruptedException e) {
            throw new RuntimeException(e);
        }
        // 停止加速按钮的listener
        findViewById(R.id.stopButton).setOnClickListener(v -> {
            //关闭子处理线程
            try {
                stopSubThread();
            } catch (UnknownHostException | SocketException | InterruptedException e) {
                throw new RuntimeException(e);
            }
            Intent vpnIntent=(Intent) intent.getParcelableExtra("VpnIntent");
            AccController.stopAcceleration(this,vpnIntent);
            Intent mainIntent = new Intent(this,MainActivity.class).setFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK|Intent.FLAG_ACTIVITY_NEW_TASK);
            this.startActivity(mainIntent);
        });

//        findViewById(R.id.stopLTE).setOnClickListener(v -> {
//            try {
//                AccController.stopLte();
//                ChartActivity.sendMsg(4,"wifi单路");
//            } catch (SocketException | UnknownHostException | InterruptedException e) {
//                throw new RuntimeException(e);
//            }
//        });
//
//        findViewById(R.id.runLTE).setOnClickListener(v -> {
//            try {
//                AccController.runLte();
//                ChartActivity.sendMsg(4,"双路传输");
//            } catch (SocketException | UnknownHostException | InterruptedException e) {
//                throw new RuntimeException(e);
//            }
//        });


//        // 开始游戏的listener
//        findViewById(R.id.startGame).setOnClickListener(v -> {
////            Chart.paint.interrupt();
////            Chart.paint = null;
//            if (Chart.gameName!=null){
//                Intent intent = getApplicationContext().getPackageManager().getLaunchIntentForPackage(Chart.gameName);
//                intent.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
//                getApplicationContext().startActivity(intent);
//            }
//
//        });


    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            moveTaskToBack(true);
            return true;
        }
        return super.onKeyDown(keyCode,event);
    }

    public void runSubThread() throws UnknownHostException, SocketException, InterruptedException{
        if (LinkMsg.getInstance().getSubThread()==null||LinkMsg.getInstance().getSubThread().isInterrupted()||!LinkMsg.getInstance().getSubThread().isAlive())
            LinkMsg.getInstance().setSubThread(new Thread(new SubThreadRunnable(this)));
        if (!LinkMsg.getInstance().getSubThread().isAlive())
            LinkMsg.getInstance().getSubThread().start();
    }
    public void stopSubThread() throws UnknownHostException, SocketException, InterruptedException{
        if (LinkMsg.getInstance().getSubThread()!=null && !LinkMsg.getInstance().getSubThread().isInterrupted())
            LinkMsg.getInstance().getSubThread().interrupt();
    }

    public int getWifiRssi(){
        WifiManager wifi_service = (WifiManager)getSystemService(WIFI_SERVICE);
        WifiInfo wifiInfo = wifi_service.getConnectionInfo();
        return wifiInfo.getRssi();
    }

    void initText(){
        ipText = findViewById(R.id.ipText);
        ipText.setText(LinkMsg.getInstance().getMappedIP());
        serverText = findViewById(R.id.serverText);
        serverText.setText(ProxyServer.getServerName());
        textStatus=findViewById(R.id.netstatusText);
        textStatus.setText("双路传输");
        textDst = findViewById(R.id.dstAddr);
        textDelay_wifi=findViewById(R.id.wifidelayText);
        textLossRate=findViewById(R.id.lossRateText);
        textRssi=findViewById(R.id.RssiText);
        textDelay_latter = findViewById(R.id.delay_latter);
        textDelay_former = findViewById(R.id.delay_former);
        myChartHandler =new MyChartHandler(this);
        textTxDelay =findViewById(R.id.transportDelay);    //双路传输段时延
        textAvgDelay_f = findViewById(R.id.avgDelay_f);;   //加速前平均时延
        textAvgDelay_l = findViewById(R.id.avgDelay_l);;   //加速后平均时延
        textAvgLoss_wifi = findViewById(R.id.avgLoss_wifi);; //wifi平均丢包
        textAvgLoss_dual = findViewById(R.id.avgLoss_dual);; //双路平均丢包
        dataRecord = findViewById(R.id.dataRecord);; //双路平均丢包
    }


}