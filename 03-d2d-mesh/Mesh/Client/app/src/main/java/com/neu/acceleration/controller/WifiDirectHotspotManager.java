package com.neu.acceleration.controller;

import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import androidx.core.app.ActivityCompat;
import androidx.datastore.preferences.core.Preferences;
import androidx.datastore.core.DataStore;

import com.ustadmobile.mesh.log.MNetLoggerStdout;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;
import com.ustadmobile.mesh.vnet.wifi.ConnectBand;
import com.ustadmobile.mesh.vnet.wifi.HotspotType;
import com.ustadmobile.mesh.vnet.wifi.LocalHotspotResponse;
import com.ustadmobile.mesh.vnet.wifi.WifiDirectError;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import com.neu.acceleration.controller.ConnectUriLogger;

public class WifiDirectHotspotManager {
    private static final String TAG = "WifiDirectManager";

    private volatile AndroidVirtualNode virtualNode;
    private Context context;
    private Handler mainHandler;
    private ExecutorService executor;

    public interface HotspotStatusListener {
        void onHotspotCreated(String hotspotName);

        void onHotspotFailed(String errorMessage);
    }

    /**
     * 仅初始化 VirtualNode 不创建热点的回调接口
     */
    public interface InitListener {
        void onInitialized(AndroidVirtualNode node);

        void onError(String errorMessage);
    }

    public WifiDirectHotspotManager(Context context) {
        this.context = context;
        this.mainHandler = new Handler(Looper.getMainLooper());
        this.executor = Executors.newSingleThreadExecutor();
    }

    public void initializeAndStartHotspot(final HotspotStatusListener listener) {
        Log.i(TAG, "initializeAndStartHotspot: 开始初始化");

        // 检查权限
        if (!checkPermissions()) {
            Log.e(TAG, "initializeAndStartHotspot: 权限检查失败");
            if (listener != null) {
                mainHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        listener.onHotspotFailed("缺少必要权限，请在设置中授予位置权限");
                    }
                });
            }
            return;
        }

        Log.i(TAG, "initializeAndStartHotspot: 权限检查通过，开始后台任务");

        // 在后台线程初始化虚拟节点
        executor.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Log.i(TAG, "开始初始化WiFi Direct虚拟节点...");

                    AndroidVirtualNode node = virtualNode;
                    if (node == null) {
                        // executor 为单线程；二次检查可避免 onCreate 预初始化与按钮操作各建一个节点。
                        Log.d(TAG, "创建DataStore...");
                        DataStore<Preferences> dataStore = DataStoreHelper.INSTANCE.createDataStore(context);
                        Log.d(TAG, "DataStore创建成功");

                        Log.d(TAG, "创建AndroidVirtualNode...");
                        node = VirtualNodeFactory.INSTANCE.createAndroidVirtualNode(context, dataStore);
                        virtualNode = node;
                        ConnectUriLogger.start(node);
                        Log.d(TAG, "AndroidVirtualNode创建成功");
                    } else {
                        Log.d(TAG, "复用已初始化的AndroidVirtualNode");
                    }

                    Log.i(TAG, "虚拟节点初始化完成，开始创建WiFi Direct热点...");

                    // 检查设备是否支持5G
                    ConnectBand preferredBand = ConnectBand.BAND_5GHZ;
                    try {
                        boolean supports5G = node.getMeshWifiManager().is5GhzSupported();
                        Log.d(TAG, "设备5G支持状态: " + supports5G);
                        if (!supports5G) {
                            preferredBand = ConnectBand.BAND_2GHZ;
                        }
                    } catch (Exception e) {
                        Log.w(TAG, "无法检查5G支持，使用默认频段", e);
                        preferredBand = ConnectBand.BAND_2GHZ;
                    }

                    Log.i(TAG, "使用频段: " + (preferredBand == ConnectBand.BAND_5GHZ ? "5GHz" : "2.4GHz"));

                    // 创建WiFi Direct热点
                    Log.d(TAG, "调用setWifiHotspotEnabled...");
                    final LocalHotspotResponse response = VirtualNodeFactory.INSTANCE.setWifiHotspotEnabled(
                            node,
                            true,                           // enabled
                            preferredBand,                  // 优先使用5G频段
                            HotspotType.WIFIDIRECT_GROUP   // WiFi Direct组
                    );
                    Log.d(TAG, "setWifiHotspotEnabled调用完成");

                    final ConnectBand finalPreferredBand = preferredBand;

                    // 在主线程更新UI
                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (response != null && response.getErrorCode() == 0) {
                                // 成功
                                String hotspotName = response.getConfig() != null ?
                                        response.getConfig().getSsid() : "WiFi Direct热点";
                                String bandInfo = finalPreferredBand == ConnectBand.BAND_5GHZ ? " (5GHz)" : " (2.4GHz)";
                                Log.i(TAG, "WiFi Direct热点创建成功: " + hotspotName + bandInfo);
                                if (virtualNode != null) {
                                    String connectUri = null;
                                    try {
                                        connectUri = ((kotlinx.coroutines.flow.StateFlow<com.ustadmobile.mesh.vnet.LocalNodeState>) virtualNode.getState()).getValue().getConnectUri();
                                    } catch (Exception ignore) {
                                    }
                                    if (connectUri != null) {
                                        Log.i(TAG, "[Mesh] connectUri=" + connectUri);
                                    }
                                }
                                if (listener != null) {
                                    listener.onHotspotCreated(hotspotName + bandInfo);
                                }
                            } else {
                                // 失败
                                int errorCode = response != null ? response.getErrorCode() : -1;
                                String errorMessage = response != null ?
                                        VirtualNodeFactory.INSTANCE.getWifiDirectErrorString(response.getErrorCode()) : "未知错误";
                                Log.e(TAG, "WiFi Direct热点创建失败: errorCode=" + errorCode + ", message=" + errorMessage);
                                if (listener != null) {
                                    listener.onHotspotFailed("创建失败: " + errorMessage);
                                }
                            }
                        }
                    });

                } catch (Exception e) {
                    Log.e(TAG, "初始化WiFi Direct失败", e);
                    final String errorMessage = e.getMessage();
                    final String stackTrace = Log.getStackTraceString(e);
                    Log.e(TAG, "异常堆栈: " + stackTrace);

                    mainHandler.post(new Runnable() {
                        @Override
                        public void run() {
                            if (listener != null) {
                                listener.onHotspotFailed("初始化失败: " + errorMessage);
                            }
                        }
                    });
                }
            }
        });
    }

    /**
     * 如果未初始化 VirtualNode，则进行初始化但不建热点。
     */
    public void ensureVirtualNodeInitialized(final InitListener listener) {
        if (virtualNode != null) {
            if (listener != null) {
                mainHandler.post(() -> listener.onInitialized(virtualNode));
            }
            return;
        }

        if (!checkPermissions()) {
            if (listener != null) {
                mainHandler.post(() -> listener.onError("缺少必要权限"));
            }
            return;
        }

        executor.execute(() -> {
            try {
                AndroidVirtualNode node = virtualNode;
                if (node == null) {
                    DataStore<Preferences> dataStore = DataStoreHelper.INSTANCE.createDataStore(context);
                    node = VirtualNodeFactory.INSTANCE.createAndroidVirtualNode(context, dataStore);
                    virtualNode = node;
                    ConnectUriLogger.start(node);
                }

                AndroidVirtualNode initializedNode = node;

                mainHandler.post(() -> {
                    if (listener != null) listener.onInitialized(initializedNode);
                });
            } catch (Exception e) {
                String err = e.getMessage();
                mainHandler.post(() -> {
                    if (listener != null) listener.onError(err);
                });
            }
        });
    }

    private boolean checkPermissions() {
        // 只检查基本的WiFi权限，位置权限由MainActivity处理
        String[] requiredPermissions = {
                android.Manifest.permission.CHANGE_WIFI_STATE,
                android.Manifest.permission.ACCESS_WIFI_STATE,
                android.Manifest.permission.WAKE_LOCK
        };

        for (String permission : requiredPermissions) {
            if (ActivityCompat.checkSelfPermission(context, permission)
                    != PackageManager.PERMISSION_GRANTED) {
                Log.w(TAG, "缺少权限: " + permission);
                return false;
            }
        }
        return true;
    }

    public void stopHotspot() {
        if (virtualNode != null) {
            executor.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        VirtualNodeFactory.INSTANCE.setWifiHotspotEnabled(
                                virtualNode,
                                false,
                                ConnectBand.BAND_5GHZ,
                                HotspotType.WIFIDIRECT_GROUP
                        );
                        Log.i(TAG, "WiFi Direct热点已停止");
                    } catch (Exception e) {
                        Log.e(TAG, "停止WiFi Direct热点失败", e);
                    }
                }
            });
        }
    }

    public void cleanup() {
        if (virtualNode != null) {
            virtualNode.close();
            virtualNode = null;
        }
        if (executor != null && !executor.isShutdown()) {
            executor.shutdown();
        }
    }

    public AndroidVirtualNode getVirtualNode() {
        return virtualNode;
    }

    public String getConnectUri() {
        if (virtualNode == null) return null;
        try {
            return ((kotlinx.coroutines.flow.StateFlow<com.ustadmobile.mesh.vnet.LocalNodeState>) virtualNode.getState()).getValue().getConnectUri();
        } catch (Exception e) {
            return null;
        }
    }
} 
