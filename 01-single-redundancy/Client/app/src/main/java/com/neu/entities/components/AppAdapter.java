package com.neu.entities.components;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.util.Log;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.BaseAdapter;
import android.widget.ImageView;
import android.widget.TextView;
import com.neu.acceleration.R;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

public class AppAdapter extends BaseAdapter {
    public static List<String> test(Context context) {
        List<String> res = new ArrayList<>();
        List<PackageInfo> packageInfos = context.getPackageManager().getInstalledPackages(0);
        for(PackageInfo info:packageInfos) {
//            if((info.applicationInfo.flags & ApplicationInfo.CATEGORY_GAME ) == 1) {
                res.add(info.applicationInfo.loadLabel(context.getPackageManager()).toString());
//            }

        }
        if(res.isEmpty())
            res.add("空");
        return res;
    }

    public static List<App> getData(Context context) {
        // 设定指定的应用范围
        // 这个之后可以直接改到packageNameList中
        Set<String> appSet = new HashSet<>();

        // 常用测试与目标应用白名单（也可直接在界面选择 allApp 全局代理）
        appSet.add("com.neu.speedtest");            // 配套吞吐测速工具 SpeedTestApp
        appSet.add("com.neu.testgame");             // 配套端到端时延分解测试工具 TestGame
        appSet.add("com.tencent.tmgp.sgame");       // 实时移动游戏示例
        appSet.add("com.tencent.mm");               // 微信
        appSet.add("com.ss.android.ugc.aweme");     // 短视频流媒体示例
        appSet.add("com.ss.android.article.news");  // 新闻资讯示例
        appSet.add("tv.danmaku.bilibili");          // 视频流媒体示例
        appSet.add("com.termux");                   // Termux 终端工具


        List<App> res = new ArrayList<>();
        //截获全部数据的选项
//        res.add(new App(0,"allApp",null, ContextCompat.getDrawable(context, R.drawable.catchall)));
        res.add(App.allApp);
        //筛选手机应用和上面列出应用的交集
        List<PackageInfo> packageInfos = context.getPackageManager().getInstalledPackages(0);
        for(PackageInfo info:packageInfos) {
            if((info.applicationInfo.flags & ApplicationInfo.FLAG_SYSTEM ) != 1) { //判断是否是系统应用
                Log.d("info",info.applicationInfo.packageName);
                if(appSet.contains(info.applicationInfo.packageName)) {
                    Log.d("contain", info.applicationInfo.packageName);
                    res.add(new App(info.applicationInfo.uid,
                            info.applicationInfo.loadLabel(context.getPackageManager()).toString(),
                            info.applicationInfo.packageName,
                            info.applicationInfo.loadIcon(context.getPackageManager())
                    ));
                }
            }

        }

        if(res.isEmpty()) {
            return null;
        }
        return res;
    }


    private List<App> mData;
    private LayoutInflater minflater;

    public AppAdapter(LayoutInflater inflater, List<App> data) {
        this.mData = data;
        this.minflater = inflater;
    }


    @Override
    public int getCount() {
        return mData.size();
    }

    @Override
    public Object getItem(int i) {
        return null;
    }

    @Override
    public long getItemId(int i) {
        return 0;
    }

    @Override
    public View getView(int i, View view, ViewGroup viewGroup) {
        View viewApp = minflater.inflate(R.layout.app_label,null); //加载子布局作为view
        App app = mData.get(i);
        ImageView icon = (ImageView) viewApp.findViewById(R.id.app_icon);
        TextView label = (TextView) viewApp.findViewById(R.id.app_label);

        icon.setImageDrawable(app.getIcon());
        label.setText(app.getLabel());

        return viewApp;
    }
}
