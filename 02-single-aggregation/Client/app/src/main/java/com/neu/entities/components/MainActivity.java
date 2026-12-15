package com.neu.entities.components;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Intent;
import android.net.VpnService;
import android.os.Handler;
import android.os.Message;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.widget.AdapterView;
import android.widget.Spinner;
import androidx.appcompat.app.AppCompatActivity;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import com.neu.acceleration.controller.AccController;
import com.neu.acceleration.R;
import com.neu.entities.*;
import com.neu.entities.node.ProxyServer;


import java.lang.ref.WeakReference;
import java.util.Calendar;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    @SuppressLint("StaticFieldLeak")
    private static Context context;
    private static Intent vpnIntent;
    static MyMainHandler myMainHandler;
    private static class MyMainHandler extends Handler {
        //弱引用，在垃圾回收时，被回收
        private final WeakReference<MainActivity> mactivity;
        MyMainHandler(MainActivity activity){
            mactivity=new WeakReference<MainActivity>(activity);
        }
        @Override
        public void handleMessage(Message msg){
            super.handleMessage(msg);
            MainActivity activity = mactivity.get();
            switch (msg.what) {
                case 0:
//                    activity.startAcceleration(); //启动加速
                    AccController.startAcceleration(activity,vpnIntent); //启动加速
                    break;
                default:
                    Log.e("ChartActivity","Handler error");
            }
        }
    }
    public static void sendMsg(int what,Object obj){
        if (myMainHandler !=null){
            Handler handler= myMainHandler;
            Message msg = Message.obtain();
            msg.what = what;
            msg.obj = obj;
            handler.sendMessage(msg); //传递信息
        }
    }


    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        context = getApplicationContext();                                //上下文
        vpnIntent = new Intent(this, SplbVpnService.class); //vpn服务
        LayoutInflater inflater = getLayoutInflater();                   //布局加载器
        myMainHandler =new MyMainHandler(this);                   //handler初始化
        //版本号
        TextView versionText=findViewById(R.id.verText);
        String version="ver: 0."+(Calendar.getInstance().get(Calendar.MONTH)+1)+ "." +Calendar.getInstance().get(Calendar.DATE);
        versionText.setText(version);

        //app选择
        Spinner appList = findViewById(R.id.appList);
        List<App> appData = AppAdapter.getData(getApplicationContext());//初始化应用列表
        if(appData!=null) {
            AppAdapter adapter = new AppAdapter(inflater, appData);
            appList.setAdapter(adapter);
            SplbVpnService.packageNameList.add(appData.get(0).getPackageName());

            appList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() { //下拉菜单的事件监听器
                @Override
                public void onItemSelected(AdapterView<?> adapterView, View view, int i, long l) {
                    LinkMsg.getInstance().setApp(appData.get(i));

//                    SplbVpnService.packageNameList.clear();
//                    if(appData.get(i).getPackageName()!=null){
//                        SplbVpnService.packageNameList.add(appData.get(i).getPackageName());
////                        MyLineChart.gameName = appData.get(i).getPackageName();
//                        appData.get(i).getUid();
//                        Log.d("name", appData.get(i).getPackageName());
//                    }
                }
                @Override
                public void onNothingSelected(AdapterView<?> adapterView) {

                }
            });
        } else {
            appList.setAdapter(null);
        }

        //服务器选择
        Spinner serverList = findViewById(R.id.serverList);
        ServerAdapter serverAdapter = new ServerAdapter(inflater);
        serverList.setAdapter(serverAdapter);
        serverList.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int i, long id) {
                ProxyServer.setServer((String) serverAdapter.getItem(i));
            }
            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });


        //  开始按钮的监听器
        findViewById(R.id.startButton).setOnClickListener(v -> {
            Log.i("UI_Msg","start Acceleration!! server: "+ProxyServer.getServerName());
            //将被加速应用信息载入
            chooseApp();
            //启动vpn
            startVpnService();
        });
    }

    private void chooseApp(){
        SplbVpnService.packageNameList.clear();
        if(LinkMsg.getInstance().getApp().getPackageName()!=null){
            SplbVpnService.packageNameList.add(LinkMsg.getInstance().getApp().getPackageName());
            Log.d("UI_Msg", "accelerate app :  "+LinkMsg.getInstance().getApp().getPackageName());
        }
    }

    private void startVpnService(){
        Intent intent = VpnService.prepare(this);
        // 启动vpn前的准备工作
        if (intent != null) {
            startActivityForResult(intent, 0);
        } else {
            onActivityResult(0, RESULT_OK, null);
        }
    }

    public static Context getContext(){
        return context;
    }

    //获取安卓设备ID
    public static String getAndroidId (Context context) {
        return Settings.System.getString(context.getContentResolver(), Settings.System.ANDROID_ID);
    }

    @Override
    protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (result == RESULT_OK) {
            //获取安卓id标识
//            startLink();
            AccController.startLink(this);
        }
    }

    /*
     * 判断服务是否启动,context上下文对象 ，className服务的name
     */
    public static boolean isServiceRunning(Context mContext, String className) {
        boolean isRunning = false;
        ActivityManager activityManager = (ActivityManager) mContext
                .getSystemService(Context.ACTIVITY_SERVICE);
        List<ActivityManager.RunningServiceInfo> serviceList = activityManager
                .getRunningServices(30);

        if (!(serviceList.size() > 0)) {
            return false;
        }

        for (int i = 0; i < serviceList.size(); i++) {
            if (serviceList.get(i).service.getClassName().equals(className)) {
                isRunning = true;
                break;
            }
        }
        return isRunning;
    }


}

