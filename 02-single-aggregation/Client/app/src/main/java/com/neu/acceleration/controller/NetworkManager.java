package com.neu.acceleration.controller;

import android.content.Context;
import android.net.*;
import android.util.Log;
import androidx.annotation.NonNull;
import com.neu.entities.LinkMsg;
import com.neu.entities.components.ChartActivity;
import com.neu.entities.components.MainActivity;
import com.neu.entities.MyClientSocket;
import com.neu.entities.HonHdr;

import java.io.IOException;
import java.net.DatagramSocket;
import java.util.Objects;

public class NetworkManager {
    private static ConnectivityManager manager = null;
    static LinkMsg linkMsg=LinkMsg.getInstance();
    private static DatagramSocket lteSocket;
    private static DatagramSocket wifiSocket;
//    private static ConnectivityManager.NetworkCallback lteCallback=null;
//    private static ConnectivityManager.NetworkCallback wifiCallback=null;
//    private static Network lteNetwork=null;
//    private static Network wifiNetwork=null;


    /**
     * 总：创建线程 ->创建socket ->创建callback ->(申请网络 ->网络绑定到socket上)
     * 申请：创建callback ->(申请网络 ->网络绑定到socket上)
     * 停止：解绑网络 ->（请求结束） ->清空callback
     */
    //获取ConnectivityManager对象
    private  static ConnectivityManager getConManager(){
        if(manager == null){
            Context context = MainActivity.getContext();
            manager = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
        }
        return manager;
    }

    //将socket绑定到cellular网络
    public static synchronized void bindLTENetwork(DatagramSocket socket){
        ConnectivityManager man = getConManager();
        if (lteSocket != socket) {
            releaseLTE();
            lteSocket = socket;
        }
        NetworkCapabilities capabilities = linkMsg.getLteNetwork() == null
                ? null : man.getNetworkCapabilities(linkMsg.getLteNetwork());
        if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) {
            try {
                linkMsg.getLteNetwork().bindSocket(socket);
                MyClientSocket.setReady(HonHdr.PATH_LTE, true);
                return;
            } catch (IOException e) {
                MyClientSocket.setReady(HonHdr.PATH_LTE, false);
                Log.w("Network_Msg", "LTE socket rebind failed", e);
            }
        }
        //以callback作为是否申请网络的判断依据
        if (linkMsg.getLteCallback()==null){
            //创建callback
            linkMsg.setLteCallback(getCallback(socket,"lte"));
            //请求网络
            try{
                man.requestNetwork(getCellularNetworkRequest(),linkMsg.getLteCallback());
                Log.i("Network_Msg","请求lte网络");
            }catch (RuntimeException e){
//            e.printStackTrace();
                throw e;
            }
        }
    }

    //将socket从cellular网络解绑
    public static synchronized void releaseLTE(){
        ConnectivityManager man = getConManager();
        MyClientSocket.setReady(HonHdr.PATH_LTE, false);
        linkMsg.setLteNetwork(null);
        lteSocket = null;
        if (linkMsg.getLteCallback()==null)
            return;
        try{
            man.unregisterNetworkCallback(linkMsg.getLteCallback());
            linkMsg.setLteNetwork(null);
            linkMsg.setLteCallback(null);
        }catch (RuntimeException e){
//            e.printStackTrace();
            throw e;
        }
    }

    //将socket绑定到wifi网络
    public static synchronized void bindWifiNetwork(DatagramSocket socket){
        ConnectivityManager man = getConManager();
        if (wifiSocket != socket) {
            releaseWifi();
            wifiSocket = socket;
        }
        NetworkCapabilities capabilities = linkMsg.getWifiNetwork() == null
                ? null : man.getNetworkCapabilities(linkMsg.getWifiNetwork());
        if (capabilities != null && capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) {
            try {
                linkMsg.getWifiNetwork().bindSocket(socket);
                MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
                return;
            } catch (IOException e) {
                MyClientSocket.setReady(HonHdr.PATH_WIFI, false);
                Log.w("Network_Msg", "Wi-Fi socket rebind failed", e);
            }
        }
        //以callback作为是否申请网络的判断依据
        if (linkMsg.getWifiCallback()==null){
            //创建callback
            linkMsg.setWifiCallback(getCallback(socket,"wifi"));
            //请求网络
            try{
                man.requestNetwork(getWifiNetworkRequest(),linkMsg.getWifiCallback());
                Log.i("Network_Msg","请求wifi网络");
            }catch (RuntimeException e){
//            e.printStackTrace();
                throw e;
            }
        }
    }

    //将socket从wifi网络解绑
    public static synchronized void releaseWifi(){
        ConnectivityManager man = getConManager();
        MyClientSocket.setReady(HonHdr.PATH_WIFI, false);
        linkMsg.setWifiNetwork(null);
        wifiSocket = null;
        if (linkMsg.getWifiCallback()==null)
            return;
        try{
            man.unregisterNetworkCallback(linkMsg.getWifiCallback());
            linkMsg.setWifiNetwork(null);
            linkMsg.setWifiCallback(null);
        }catch (RuntimeException e){
//            e.printStackTrace();
            throw e;
        }
    }

    //获取wifi网络类型的NetworkRequest
    private static NetworkRequest getWifiNetworkRequest(){
        NetworkRequest.Builder defaultBuilder = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        return defaultBuilder.build();
    }

    //获取cellular网络类型的NetworkRequest
    private static NetworkRequest getCellularNetworkRequest(){
        NetworkRequest.Builder defaultBuilder = new NetworkRequest.Builder()
                .addTransportType(NetworkCapabilities.TRANSPORT_CELLULAR)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET);
        return defaultBuilder.build();
    }


    private static synchronized ConnectivityManager.NetworkCallback getCallback(DatagramSocket socket,String transType){
        ConnectivityManager man = getConManager();
        return new ConnectivityManager.NetworkCallback(){
            @Override
            public void onAvailable(@NonNull Network network) {
                super.onAvailable(network);
                synchronized (NetworkManager.class) {
                if ((Objects.equals(transType, "wifi") ? linkMsg.getWifiCallback() : linkMsg.getLteCallback()) != this)
                    return;
                try {
                    network.bindSocket(socket);
                    Log.i("Network_Msg","绑定"+transType+"到网络："+network);
                    if (Objects.equals(transType, "wifi")){
                        linkMsg.setWifiNetwork(network);
                        MyClientSocket.setReady(HonHdr.PATH_WIFI, true);
                    }
                    else{
                        linkMsg.setLteNetwork(network);
                        MyClientSocket.setReady(HonHdr.PATH_LTE, true);
                    }

                } catch (IOException e) {
                    MyClientSocket.setReady(Objects.equals(transType, "wifi") ? HonHdr.PATH_WIFI : HonHdr.PATH_LTE, false);
                    e.printStackTrace();
                }
                }
            }
            @Override
            public void onUnavailable() {
                super.onUnavailable();
                synchronized (NetworkManager.class) {
                if ((Objects.equals(transType, "wifi") ? linkMsg.getWifiCallback() : linkMsg.getLteCallback()) != this)
                    return;
                Log.w("Network_Msg",transType+"-----网络不可达");
                if (Objects.equals(transType, "wifi")){
                    linkMsg.setWifiNetwork(null);
                    linkMsg.setWifiCallback(null);
                    MyClientSocket.setReady(HonHdr.PATH_WIFI, false);
                }
                else{
                    linkMsg.setLteNetwork(null);
                    linkMsg.setLteCallback(null);
                    MyClientSocket.setReady(HonHdr.PATH_LTE, false);
                }
                }
            }

            @Override
            public void onLost(@NonNull Network network) {
                super.onLost(network);
                synchronized (NetworkManager.class) {
                if ((Objects.equals(transType, "wifi") ? linkMsg.getWifiCallback() : linkMsg.getLteCallback()) != this)
                    return;
                Log.w("Network_Msg",transType+" onLost");
                if (Objects.equals(transType, "wifi")){
                    if (!network.equals(linkMsg.getWifiNetwork())) return;
                    linkMsg.setWifiNetwork(null);
                    MyClientSocket.setReady(HonHdr.PATH_WIFI, false);
                    NetworkScheduling.onWifiBad();
                    ChartActivity.sendMsg(3,"wifi断开");
                }
                else{
                    if (!network.equals(linkMsg.getLteNetwork())) return;
                    linkMsg.setLteNetwork(null);
                    MyClientSocket.setReady(HonHdr.PATH_LTE, false);
                    NetworkScheduling.onLteBad();
                }
                }
            }
        };
    }


    public static boolean isWifiConnect(){
        return linkMsg.getWifiCallback() != null;
    }


    public static boolean isLTEConnect(){
        if (linkMsg.getLteCallback()==null || !MyClientSocket.isLteReady)
            return false;
        else
            return true;
    }





}
