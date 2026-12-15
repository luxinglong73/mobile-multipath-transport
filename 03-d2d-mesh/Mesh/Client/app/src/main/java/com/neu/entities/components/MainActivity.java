package com.neu.entities.components;

import android.annotation.SuppressLint;
import android.app.ActivityManager;
import android.content.Intent;
import android.net.VpnService;
import android.os.Build;
import android.os.Handler;
import android.os.Message;
import android.provider.Settings;
import android.view.LayoutInflater;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.ImageView;
import android.widget.Spinner;
import android.widget.Toast;
import android.Manifest;
import android.content.pm.PackageManager;
import androidx.activity.result.ActivityResultLauncher;
import androidx.appcompat.app.AlertDialog;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

import android.content.Context;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.widget.TextView;
import com.neu.acceleration.controller.AccController;
import com.neu.acceleration.controller.Uplink;
import com.neu.acceleration.controller.UplinkScheduler;
import com.neu.acceleration.controller.WifiDirectHotspotManager;
import com.neu.acceleration.controller.NodeCoroutineHelper;
import com.neu.acceleration.controller.Downlink;
import com.neu.acceleration.controller.ExperimentMethodManager;
import com.neu.acceleration.d2d.D2dAccessPolicy;
import com.neu.acceleration.d2d.D2dScenario;
import com.neu.acceleration.d2d.D2dSessionController;
import com.neu.acceleration.d2d.D2dSessionDescriptor;
import com.neu.acceleration.d2d.D2dTrafficRole;
import com.neu.acceleration.d2d.RelaySessionRegistry;
import com.neu.acceleration.R;
import com.neu.entities.*;
import com.neu.entities.node.ProxyServer;
import com.journeyapps.barcodescanner.ScanContract;
import com.journeyapps.barcodescanner.ScanOptions;
import com.google.zxing.BarcodeFormat;
import com.google.zxing.WriterException;
import com.google.zxing.common.BitMatrix;
import com.google.zxing.qrcode.QRCodeWriter;
import com.ustadmobile.mesh.vnet.AndroidVirtualNode;
import com.ustadmobile.mesh.vnet.MeshConnectLink;
import com.ustadmobile.mesh.vnet.wifi.WifiConnectConfig;
import kotlinx.serialization.json.Json;
import android.graphics.Bitmap;
import android.graphics.Color;

import com.neu.acceleration.mesh.MeshTransferManager;

import java.lang.ref.WeakReference;
import java.util.Calendar;
import java.util.List;

public class MainActivity extends AppCompatActivity {
    private static final String TAG = "MainActivity";
    static final int VPN_PERMISSION_REQUEST_CODE = 2001;

    enum StartAction {
        START_VPN,
        OPEN_RELAY_MONITOR
    }
    @SuppressLint("StaticFieldLeak")
    private static Context context;
    private static Intent vpnIntent;
    static MyMainHandler myMainHandler;

    // WiFi Direct 热点管理器
    WifiDirectHotspotManager wifiDirectManager;
    // Mesh 传输管理器（静态，避免 Activity 生命周期影响）
    private static MeshTransferManager meshTransferManager;
    // 标记本机是否为热点创建者（主设备）
    private boolean isHotspotCreator = false;
    private boolean globalProxyMode = false;
    private boolean d2dOnlyEnabled = false;
    private D2dScenario selectedScenario = D2dScenario.TWO_HELP_ONE;
    private final Handler d2dStatusHandler = new Handler();
    private final Runnable d2dStatusUpdater = new Runnable() {
        @Override
        public void run() {
            refreshD2dStatus();
            d2dStatusHandler.postDelayed(this, 1000);
        }
    };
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

        // 初始化WiFi Direct管理器并立即确保 VirtualNode 初始化
        wifiDirectManager = new WifiDirectHotspotManager(this);
        wifiDirectManager.ensureVirtualNodeInitialized(null);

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

        Spinner experimentMethodSpinner = findViewById(R.id.experimentMethodSpinner);
        final ExperimentMethodManager.Method[] methods = ExperimentMethodManager.Method.values();
        String[] experimentMethods = new String[methods.length];
        for (int i = 0; i < methods.length; i++) {
            experimentMethods[i] = ExperimentMethodManager.label(methods[i]);
        }
        ArrayAdapter<String> experimentMethodAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, experimentMethods);
        experimentMethodAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        experimentMethodSpinner.setAdapter(experimentMethodAdapter);
        ExperimentMethodManager.Method selectedMethod = ExperimentMethodManager.get();
        experimentMethodSpinner.setSelection(selectedMethod.ordinal());
        experimentMethodSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                ExperimentMethodManager.set(methods[position]);
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
                ExperimentMethodManager.set(ExperimentMethodManager.Method.LEGACY);
            }
        });


        //  开始按钮的监听器
        findViewById(R.id.startButton).setOnClickListener(v -> {
            D2dSessionController sessionController = D2dSessionController.getInstance();
            StartAction action = resolveStartAction(
                    sessionController.isConfigured(), sessionController.isRelayProvider());
            if (action == StartAction.OPEN_RELAY_MONITOR) {
                Intent monitorIntent = new Intent(this, ChartActivity.class);
                monitorIntent.putExtra(ChartActivity.EXTRA_RELAY_MONITOR, true);
                startActivity(monitorIntent);
                return;
            }
            Log.i("UI_Msg","start Acceleration!! server: "+ProxyServer.getServerName());
            //将被加速应用信息载入
            chooseApp();
            //启动vpn
            startVpnService();
        });

        // 创建热点按钮（主设备）
        findViewById(R.id.createHotspotButton).setOnClickListener(v -> {
            Log.i(TAG, "创建热点按钮点击");
            checkPermissionsAndCreateHotspot();
        });

        // 连接热点按钮（辅助设备）
        findViewById(R.id.connectHotspotButton).setOnClickListener(v -> {
            Log.i(TAG, "连接热点按钮点击");
            checkPermissionsAndScanQrCode();
        });
        findViewById(R.id.d2dOnlyButton).setOnClickListener(v -> toggleD2dOnly());

        Spinner d2dScenarioSpinner = findViewById(R.id.d2dScenarioSpinner);
        String[] scenarioLabels = new String[]{"一助二（本机供网）", "二助一（本机被助力）"};
        ArrayAdapter<String> scenarioAdapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, scenarioLabels);
        scenarioAdapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        d2dScenarioSpinner.setAdapter(scenarioAdapter);
        d2dScenarioSpinner.setSelection(1);
        d2dScenarioSpinner.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override
            public void onItemSelected(AdapterView<?> parent, View view, int position, long id) {
                selectedScenario = position == 0
                        ? D2dScenario.ONE_HELP_TWO : D2dScenario.TWO_HELP_ONE;
            }

            @Override
            public void onNothingSelected(AdapterView<?> parent) {
            }
        });

        d2dStatusHandler.post(d2dStatusUpdater);
    }

    static StartAction resolveStartAction(boolean d2dConfigured, boolean relayProvider) {
        return d2dConfigured && relayProvider
                ? StartAction.OPEN_RELAY_MONITOR : StartAction.START_VPN;
    }

    private void chooseApp(){
        SplbVpnService.packageNameList.clear();
        if (globalProxyMode) {
            Log.d("UI_Msg", "global proxy mode enabled");
            return;
        }
        if(LinkMsg.getInstance().getApp().getPackageName()!=null){
            SplbVpnService.packageNameList.add(LinkMsg.getInstance().getApp().getPackageName());
            Log.d("UI_Msg", "accelerate app :  "+LinkMsg.getInstance().getApp().getPackageName());
        }
    }

    private void toggleD2dOnly() {
        D2dSessionController controller = D2dSessionController.getInstance();
        if (!controller.isConfigured() || !controller.isBeneficiary()) {
            Toast.makeText(this, "只有被助力机可以切换借网策略", Toast.LENGTH_SHORT).show();
            return;
        }
        if (controller.getDescriptor().getScenario() == D2dScenario.ONE_HELP_TWO) {
            Toast.makeText(this, "一助二的被助力机固定使用纯借网", Toast.LENGTH_SHORT).show();
            return;
        }
        d2dOnlyEnabled = !d2dOnlyEnabled;
        globalProxyMode = true;
        Downlink.getInstance().setRelayOnly(false);
        Downlink.getInstance().setAuxiliaryDevice(false);
        SplbVpnService.packageNameList.clear();
        controller.setManualBorrowOnly(d2dOnlyEnabled);
        String text = d2dOnlyEnabled ? "纯借网 ON" : "自动聚合 ON";
        TextView button = findViewById(R.id.d2dOnlyButton);
        button.setText(text);
        Toast.makeText(this, text, Toast.LENGTH_SHORT).show();
    }

    private void refreshD2dStatus() {
        TextView statusView = findViewById(R.id.d2dStatusText);
        if (statusView == null) {
            return;
        }
        D2dSessionController controller = D2dSessionController.getInstance();
        if (!controller.isConfigured()) {
            statusView.setText("D2D 未配置");
            return;
        }
        int peers = controller.isRelayProvider()
                ? RelaySessionRegistry.shared().size()
                : Integer.bitCount(controller.getActiveD2dMask());
        D2dAccessPolicy policy = controller.getEffectivePolicy();
        statusView.setText(controller.getDescriptor().getScenario().name()
                + " | " + controller.getRole().name()
                + " | 对端 " + peers + "/" + controller.getExpectedPeerCount()
                + " | " + policy.name());
    }

    private void startVpnService(){
        Intent intent = VpnService.prepare(this);
        // 启动vpn前的准备工作
        if (intent != null) {
            startActivityForResult(intent, VPN_PERMISSION_REQUEST_CODE);
        } else {
            onActivityResult(VPN_PERMISSION_REQUEST_CODE, RESULT_OK, null);
        }
    }

    static boolean isVpnPermissionGranted(int requestCode, int resultCode) {
        return requestCode == VPN_PERMISSION_REQUEST_CODE && resultCode == RESULT_OK;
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
        if (isVpnPermissionGranted(request, result)) {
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

    // ==================== D2D 热点功能 ====================

    private static final int PERMISSION_REQUEST_CODE = 1001;
    private static final int PERMISSION_REQUEST_HOTSPOT = 1002;
    private static final int PERMISSION_REQUEST_SCAN = 1003;
    private static final String[] REQUIRED_PERMISSIONS;

    static {
        if (Build.VERSION.SDK_INT >= 33) {
            // Android 13+
            REQUIRED_PERMISSIONS = new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA,
                Manifest.permission.NEARBY_WIFI_DEVICES
            };
        } else if (Build.VERSION.SDK_INT >= 31) {
            // Android 12
            REQUIRED_PERMISSIONS = new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA,
                Manifest.permission.BLUETOOTH_CONNECT
            };
        } else {
            // Android 11 及以下
            REQUIRED_PERMISSIONS = new String[]{
                Manifest.permission.ACCESS_FINE_LOCATION,
                Manifest.permission.ACCESS_COARSE_LOCATION,
                Manifest.permission.CAMERA
            };
        }
    }

    // 二维码扫描结果
    private final ActivityResultLauncher<ScanOptions> barcodeLauncher = registerForActivityResult(
        new ScanContract(),
        result -> {
            if (result.getContents() != null) {
                String hotspotInfo = result.getContents();
                Log.i(TAG, "扫描到热点信息: " + hotspotInfo);
                connectToHotspot(hotspotInfo);
            } else {
                Toast.makeText(this, "扫描取消", Toast.LENGTH_SHORT).show();
            }
        }
    );

    private void checkPermissionsAndCreateHotspot() {
        if (checkPermissions()) {
            createHotspotAndShowQrCode();
        } else {
            ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, PERMISSION_REQUEST_HOTSPOT);
        }
    }

    private void checkPermissionsAndScanQrCode() {
        if (checkPermissions()) {
            startQrCodeScanner();
        } else {
            ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, PERMISSION_REQUEST_SCAN);
        }
    }

    private boolean checkPermissions() {
        for (String permission : REQUIRED_PERMISSIONS) {
            if (ContextCompat.checkSelfPermission(this, permission) != PackageManager.PERMISSION_GRANTED) {
                return false;
            }
        }
        return true;
    }

    private void requestPermissions() {
        ActivityCompat.requestPermissions(this, REQUIRED_PERMISSIONS, PERMISSION_REQUEST_CODE);
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        boolean allGranted = true;
        for (int result : grantResults) {
            if (result != PackageManager.PERMISSION_GRANTED) {
                allGranted = false;
                break;
            }
        }

        if (allGranted) {
            Toast.makeText(this, "权限已授予", Toast.LENGTH_SHORT).show();
            // 根据请求类型继续操作
            if (requestCode == PERMISSION_REQUEST_HOTSPOT) {
                createHotspotAndShowQrCode();
            } else if (requestCode == PERMISSION_REQUEST_SCAN) {
                startQrCodeScanner();
            }
        } else {
            Toast.makeText(this, "需要权限才能使用热点功能", Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 创建热点并显示二维码（主设备）
     */
    private void createHotspotAndShowQrCode() {
        stopMeshTransfer();
        D2dSessionController.getInstance().clear();
        Log.i(TAG, "开始创建 WiFi Direct 热点...");
        Toast.makeText(this, "正在创建热点...", Toast.LENGTH_SHORT).show();

        // 初始化 WiFi Direct 管理器
        if (wifiDirectManager == null) {
            wifiDirectManager = new WifiDirectHotspotManager(this);
        }

        // 创建热点
        wifiDirectManager.initializeAndStartHotspot(new WifiDirectHotspotManager.HotspotStatusListener() {
            @Override
            public void onHotspotCreated(String hotspotName) {
                Log.i(TAG, "WiFi Direct 热点创建成功: " + hotspotName);

                // 标记为主设备
                isHotspotCreator = true;

                // 获取 connectUri 并生成二维码
                String connectUri = wifiDirectManager.getConnectUri();
                if (connectUri != null) {
                    D2dSessionController controller = D2dSessionController.getInstance();
                    D2dSessionDescriptor descriptor = controller.configureCreator(
                            selectedScenario, connectUri, getAndroidId(MainActivity.this));
                    globalProxyMode = controller.isBeneficiary();
                    SplbVpnService.packageNameList.clear();

                    if (controller.isRelayProvider()) {
                        UplinkScheduler.getInstance().setLaneAvailable(HonHdr.PATH_D2D_1, false);
                        UplinkScheduler.getInstance().setLaneAvailable(HonHdr.PATH_D2D_2, false);
                        AccController.startRelayOnly();
                    } else {
                        Downlink.getInstance().setRelayOnly(false);
                        Downlink.getInstance().setAuxiliaryDevice(false);
                        controller.applyInitialPolicy();
                    }
                    startMeshTransfer(controller.getRole(), controller.getExpectedPeerCount());
                    Log.i(TAG, "D2D session QR created: " + descriptor.getScenario());
                    showQrCodeForUri(descriptor.encode());
                } else {
                    Toast.makeText(MainActivity.this, "获取连接信息失败", Toast.LENGTH_SHORT).show();
                }

                Toast.makeText(MainActivity.this, "热点已创建: " + hotspotName, Toast.LENGTH_LONG).show();
            }

            @Override
            public void onHotspotFailed(String errorMessage) {
                Log.e(TAG, "WiFi Direct 热点创建失败: " + errorMessage);
                Toast.makeText(MainActivity.this, "创建热点失败: " + errorMessage, Toast.LENGTH_LONG).show();
            }
        });
    }

    /**
     * 为 connectUri 生成并显示二维码
     */
    private void showQrCodeForUri(String connectUri) {
        try {
            Bitmap qrBitmap = generateQRCode(connectUri, 500);
            showQrCodeDialog(qrBitmap);
        } catch (WriterException e) {
            Log.e(TAG, "生成二维码失败", e);
            Toast.makeText(this, "生成二维码失败", Toast.LENGTH_SHORT).show();
        }
    }

    private Bitmap generateQRCode(String content, int size) throws WriterException {
        QRCodeWriter writer = new QRCodeWriter();
        BitMatrix bitMatrix = writer.encode(content, BarcodeFormat.QR_CODE, size, size);
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.RGB_565);
        for (int x = 0; x < size; x++) {
            for (int y = 0; y < size; y++) {
                bitmap.setPixel(x, y, bitMatrix.get(x, y) ? Color.BLACK : Color.WHITE);
            }
        }
        return bitmap;
    }

    private void showQrCodeDialog(Bitmap qrBitmap) {
        ImageView imageView = new ImageView(this);
        imageView.setImageBitmap(qrBitmap);
        imageView.setPadding(32, 32, 32, 32);

        new AlertDialog.Builder(this)
            .setTitle("扫码连接热点")
            .setView(imageView)
            .setPositiveButton("关闭", null)
            .show();
    }

    /**
     * 启动二维码扫描（辅助设备）
     */
    private void startQrCodeScanner() {
        ScanOptions options = new ScanOptions();
        options.setDesiredBarcodeFormats(ScanOptions.QR_CODE);
        options.setPrompt("扫描主设备的热点二维码");
        options.setBeepEnabled(true);
        options.setOrientationLocked(false);
        barcodeLauncher.launch(options);
    }

    /**
     * 连接到热点（辅助设备）
     */
    private void connectToHotspot(String scannedUri) {
        stopMeshTransfer();
        D2dSessionController.getInstance().clear();
        Log.i(TAG, "尝试连接热点: " + scannedUri);
        Toast.makeText(this, "正在连接热点...", Toast.LENGTH_SHORT).show();

        try {
            D2dSessionController sessionController = D2dSessionController.getInstance();
            D2dSessionDescriptor descriptor = sessionController.configureJoiner(
                    scannedUri, getAndroidId(this));

            // 解析二维码内的原始 Mesh connectUri
            MeshConnectLink link = MeshConnectLink.Companion.parseUri(
                    descriptor.getMeshUri(), Json.Default);
            WifiConnectConfig config = link.getHotspotConfig();

            if (config == null) {
                Toast.makeText(this, "二维码不包含热点配置", Toast.LENGTH_SHORT).show();
                return;
            }

            // 初始化 WiFi Direct 管理器
            if (wifiDirectManager == null) {
                wifiDirectManager = new WifiDirectHotspotManager(this);
            }

            // 初始化节点并连接
            wifiDirectManager.ensureVirtualNodeInitialized(new WifiDirectHotspotManager.InitListener() {
                @Override
                public void onInitialized(AndroidVirtualNode node) {
                    // 调用 Kotlin 辅助类连接到热点
                    NodeCoroutineHelper.connectAsStation(node, config, new NodeCoroutineHelper.ConnectCallback() {
                        @Override
                        public void onResult(boolean success, String error) {
                            if (success) {
                                Log.i(TAG, "连接热点成功");
                                Toast.makeText(MainActivity.this, "连接成功！", Toast.LENGTH_SHORT).show();

                                // station 角色由二维码场景决定，不再和热点角色绑定
                                isHotspotCreator = false;
                                globalProxyMode = sessionController.isBeneficiary();
                                SplbVpnService.packageNameList.clear();

                                if (sessionController.isRelayProvider()) {
                                    UplinkScheduler.getInstance().setLaneAvailable(
                                            HonHdr.PATH_D2D_1, false);
                                    UplinkScheduler.getInstance().setLaneAvailable(
                                            HonHdr.PATH_D2D_2, false);
                                    AccController.startRelayOnly();
                                } else {
                                    Downlink.getInstance().setRelayOnly(false);
                                    Downlink.getInstance().setAuxiliaryDevice(false);
                                    sessionController.applyInitialPolicy();
                                }
                                startMeshTransfer(sessionController.getRole(),
                                        sessionController.getExpectedPeerCount());

                                if (sessionController.isBeneficiary()) {
                                    startVpnService();
                                }
                            } else {
                                Log.e(TAG, "连接热点失败: " + error);
                                Toast.makeText(MainActivity.this, "连接失败: " + error, Toast.LENGTH_LONG).show();
                            }
                        }
                    });
                }

                @Override
                public void onError(String errorMessage) {
                    Log.e(TAG, "初始化失败: " + errorMessage);
                    Toast.makeText(MainActivity.this, "初始化失败: " + errorMessage, Toast.LENGTH_LONG).show();
                }
            });

        } catch (Exception e) {
            Log.e(TAG, "URI 解析失败", e);
            Toast.makeText(this, "二维码解析失败", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        d2dStatusHandler.removeCallbacks(d2dStatusUpdater);
        // 只清理 wifiDirectManager，不停止 MeshTransferManager
        // MeshTransferManager 是静态的，在 Activity 跳转时需要保持运行
        // 只有在应用完全退出时才手动停止
        if (isFinishing() && wifiDirectManager != null) {
            // 注意：不要在这里调用 wifiDirectManager.cleanup()
            // 因为 VirtualNode 需要在整个应用生命周期内保持活跃
            Log.i(TAG, "MainActivity onDestroy (isFinishing=true)");
        }
    }

    /**
     * 启动 Mesh 传输管理器
     * @param role 业务角色，与热点创建者/station 角色相互独立
     * @param maxPeers 本次会话最多一或两个对端
     */
    private void startMeshTransfer(D2dTrafficRole role, int maxPeers) {
        try {
            if (meshTransferManager != null && meshTransferManager.isRunning()) {
                Log.w(TAG, "Mesh 传输管理器已在运行");
                return;
            }

            meshTransferManager = role == D2dTrafficRole.BENEFICIARY
                    ? MeshTransferManager.startBeneficiary(wifiDirectManager, maxPeers)
                    : MeshTransferManager.startRelayProvider(wifiDirectManager, maxPeers);

            Log.i(TAG, "Mesh 传输管理器已启动，角色=" + role + ", maxPeers=" + maxPeers);
            Toast.makeText(this, "D2D 传输已启动", Toast.LENGTH_SHORT).show();

        } catch (Exception e) {
            Log.e(TAG, "启动 Mesh 传输管理器失败", e);
            Toast.makeText(this, "启动 D2D 传输失败: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    /**
     * 停止 Mesh 传输管理器
     */
    private void stopMeshTransfer() {
        if (meshTransferManager != null) {
            try {
                meshTransferManager.stop();
                Log.i(TAG, "Mesh 传输管理器已停止");
            } catch (Exception e) {
                Log.e(TAG, "停止 Mesh 传输管理器失败", e);
            }
            meshTransferManager = null;
        }
    }
}
