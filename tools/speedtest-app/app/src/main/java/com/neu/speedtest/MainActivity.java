package com.neu.speedtest;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;

import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());
    private SpeedTestClient client;

    private EditText host;
    private EditText port;
    private EditText fileSize;
    private EditText blockSize;
    private EditText uploadLimit;
    private Spinner protocol;
    private Spinner direction;
    private Spinner network;
    private Button start;
    private Button stop;
    private TextView live;
    private TextView result;
    private long activeTotalBytes;
    private String activeDirection = "";

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        File speedTestDir = getExternalFilesDir("speedtest");
        if (speedTestDir == null) speedTestDir = new File(getFilesDir(), "speedtest");
        client = new SpeedTestClient(speedTestDir);
        setContentView(buildUi());
        loadSettings();
        start.setOnClickListener(v -> startTest());
        stop.setOnClickListener(v -> {
            client.stop();
            live.setText("\u6b63\u5728\u505c\u6b62...");
        });
    }

    private View buildUi() {
        int pad = dp(16);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(pad, pad, pad, pad);

        TextView title = text("\u4ee3\u7406\u94fe\u8def\u6d4b\u901f", 24);
        title.setTextColor(Color.rgb(13, 71, 161));
        body.addView(title);

        host = edit("\u4ee3\u7406\u670d\u52a1\u5668 IP \u6216\u57df\u540d");
        port = edit("\u7aef\u53e3");
        fileSize = edit("\u6587\u4ef6\u5927\u5c0f\uff08MB\uff09");
        blockSize = edit("\u7559\u7a7a\u6216 0 \u81ea\u52a8\uff1aTCP 65536 / UDP 1400 \u5b57\u8282");
        uploadLimit = edit("\u4e0a\u4f20\u9650\u901f\uff08Mbps\uff0c0 \u8868\u793a\u4e0d\u9650\u901f\uff09");
        body.addView(label("\u670d\u52a1\u5668"));
        body.addView(host);
        body.addView(port);
        body.addView(label("\u6d4b\u8bd5\u53c2\u6570"));

        protocol = spinner(new String[]{"TCP", "UDP"});
        direction = spinner(new String[]{"\u4e0a\u4f20", "\u4e0b\u8f7d"});
        network = spinner(new String[]{
                "\u7cfb\u7edf\u9ed8\u8ba4\u7f51\u7edc",
                "\u4e3b\u624b\u673a\u8702\u7a9d\u7f51\u7edc",
                "Wi-Fi / D2D"});
        body.addView(protocol);
        body.addView(direction);
        body.addView(network);
        body.addView(label("\u4f20\u8f93\u6587\u4ef6\u5927\u5c0f\uff08MB\uff09"));
        body.addView(fileSize);
        body.addView(label("\u6570\u636e\u5757 / \u6570\u636e\u5305\u957f\u5ea6\uff08\u53ef\u9009\uff09"));
        body.addView(blockSize);
        body.addView(label("\u4e0a\u4f20\u541e\u5410\u91cf\u4e0a\u9650\uff08Mbps\uff09"));
        body.addView(uploadLimit);


        LinearLayout buttons = new LinearLayout(this);
        buttons.setGravity(Gravity.CENTER);
        start = new Button(this);
        start.setText("\u5f00\u59cb\u6d4b\u901f");
        stop = new Button(this);
        stop.setText("\u505c\u6b62");
        stop.setEnabled(false);
        buttons.addView(start);
        buttons.addView(stop);
        body.addView(buttons);

        live = text("\u5c1a\u672a\u5f00\u59cb", 16);
        live.setPadding(0, pad, 0, pad);
        result = text("", 18);
        result.setTextIsSelectable(true);
        body.addView(live);
        body.addView(result);

        TextView hint = text(
                "\u8bf4\u660e\uff1a\u8bf7\u5728\u670d\u52a1\u5668\u4e0a\u8fd0\u884c\u9879\u76ee server "
                        + "\u76ee\u5f55\u4e2d\u7684 SpeedTestServer\u3002"
                        + "TCP \u516c\u7f51\u7aef\u53e3 35779\uff0cUDP \u516c\u7f51\u7aef\u53e3 37778\u3002", 13);
        hint.setTextColor(Color.DKGRAY);
        hint.setPadding(0, pad, 0, 0);
        body.addView(hint);

        ScrollView scroll = new ScrollView(this);
        scroll.addView(body);
        return scroll;
    }

    private void startTest() {
        try {
            String hostValue = host.getText().toString().trim();
            if (hostValue.isEmpty()) throw new IllegalArgumentException("\u8bf7\u8f93\u5165\u670d\u52a1\u5668\u5730\u5740");
            boolean tcp = protocol.getSelectedItemPosition() == 0;
            boolean upload = direction.getSelectedItemPosition() == 0;
            String enteredPort = port.getText().toString().trim();
            if (tcp && ("37778".equals(enteredPort) || "17778".equals(enteredPort))) {
                port.setText("17779");
            }
            if (!tcp && ("35779".equals(enteredPort) || "17779".equals(enteredPort))) {
                port.setText("17779");
            }
            int portValue = integer(port, 1, 65535);
            int fileSizeMb = integer(fileSize, 1, 1024);
            int totalBytes = fileSizeMb * 1024 * 1024;
            int configuredBlock = optionalInteger(blockSize, 0, 1024 * 1024, 0);
            int block = configuredBlock == 0
                    ? (tcp ? 64 * 1024 : 1400) : configuredBlock;
            if (tcp && configuredBlock > 0 && configuredBlock < 1024) {
                throw new IllegalArgumentException("TCP \u6570\u636e\u5757\u957f\u5ea6\u81f3\u5c11\u4e3a 1024 \u5b57\u8282");
            }
            if (!tcp && configuredBlock > 60000) {
                throw new IllegalArgumentException("UDP \u6570\u636e\u5305\u957f\u5ea6\u6700\u5927\u4e3a 60000 \u5b57\u8282");
            }
            if (!tcp && block < SpeedTestProtocol.UDP_HEADER_BYTES) {
                throw new IllegalArgumentException("UDP \u6570\u636e\u5305\u957f\u5ea6\u81f3\u5c11\u4e3a "
                        + SpeedTestProtocol.UDP_HEADER_BYTES + " \u5b57\u8282");
            }
            int uploadLimitMbps = integer(uploadLimit, 0, 10000);
            activeTotalBytes = totalBytes;
            activeDirection = upload ? "\u4e0a\u4f20" : "\u4e0b\u8f7d";
            Network selectedNetwork = selectNetwork(network.getSelectedItemPosition());
            if (network.getSelectedItemPosition() != 0 && selectedNetwork == null) {
                throw new IllegalArgumentException("\u6307\u5b9a\u7684\u7f51\u7edc\u5f53\u524d\u4e0d\u53ef\u7528");
            }
            saveSettings();
            setRunning(true);
            result.setText("");
            live.setText("\u6b63\u5728\u8fde\u63a5 " + hostValue + ":" + portValue);
            executor.execute(() -> {
                try {
                    SpeedTestResult value = tcp
                            ? client.runTcp(hostValue, portValue, upload, totalBytes,
                            block, uploadLimitMbps, selectedNetwork, this::showProgress)
                            : client.runUdp(hostValue, portValue, upload, totalBytes,
                            Math.min(60000, block), uploadLimitMbps, selectedNetwork, this::showProgress);
                    main.post(() -> {
                        result.setText(value.format());
                        live.setText("\u6d4b\u8bd5\u5b8c\u6210");
                        setRunning(false);
                    });
                } catch (Exception e) {
                    main.post(() -> {
                        result.setText(e.getClass().getSimpleName() + ": " + e.getMessage());
                        live.setText("\u6d4b\u8bd5\u5931\u8d25");
                        setRunning(false);
                    });
                }
            });
        } catch (IllegalArgumentException e) {
            Toast.makeText(this, e.getMessage(), Toast.LENGTH_SHORT).show();
        }
    }

    private void showProgress(long bytes, long elapsedMs) {
        double mbps = bytes * 8.0 / Math.max(1, elapsedMs) / 1000.0;
        double doneMb = bytes / 1024.0 / 1024.0;
        double totalMb = activeTotalBytes / 1024.0 / 1024.0;
        double percent = activeTotalBytes == 0 ? 0 : bytes * 100.0 / activeTotalBytes;
        String value = String.format(Locale.US,
                "%s\uff1a%.3f Mbps  %.2f/%.2f MB  %.1f%%  %.3f s",
                activeDirection, mbps, doneMb, totalMb, Math.min(100.0, percent),
                elapsedMs / 1000.0);
        main.post(() -> live.setText(value));
    }

    private Network selectNetwork(int selection) {
        if (selection == 0) return null;
        ConnectivityManager manager =
                (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        int transport = selection == 1
                ? NetworkCapabilities.TRANSPORT_CELLULAR
                : NetworkCapabilities.TRANSPORT_WIFI;
        for (Network candidate : manager.getAllNetworks()) {
            NetworkCapabilities caps = manager.getNetworkCapabilities(candidate);
            if (caps != null && caps.hasTransport(transport)) {
                return candidate;
            }
        }
        return null;
    }

    private void setRunning(boolean running) {
        start.setEnabled(!running);
        stop.setEnabled(running);
    }

    private int optionalInteger(EditText field, int min, int max, int emptyValue) {
        String text = field.getText().toString().trim();
        if (text.isEmpty()) return emptyValue;
        try {
            int value = Integer.parseInt(text);
            if (value < min || value > max) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field.getHint() + ": " + min + "-" + max);
        }
    }
    private int integer(EditText field, int min, int max) {
        try {
            int value = Integer.parseInt(field.getText().toString().trim());
            if (value < min || value > max) throw new NumberFormatException();
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException(field.getHint() + ": " + min + "-" + max);
        }
    }

    private void loadSettings() {
        SharedPreferences p = getPreferences(MODE_PRIVATE);
        String savedHost = p.getString("host", "");
        String savedPort = p.getString("port", "17779");
        host.setText(savedHost == null ? "" : savedHost.trim());
        port.setText(savedPort == null || savedPort.trim().isEmpty()
                || "17777".equals(savedPort) || "17778".equals(savedPort)
                || "17779".equals(savedPort) ? "17779" : savedPort);
        fileSize.setText(p.getString("fileSize", "100"));
        String savedBlock = p.getString("block", "");
        blockSize.setText("1400".equals(savedBlock) ? "" : savedBlock);
        uploadLimit.setText(p.getString("uploadLimit", "0"));
    }

    private void saveSettings() {
        getPreferences(MODE_PRIVATE).edit()
                .putString("host", host.getText().toString().trim())
                .putString("port", port.getText().toString().trim())
                .putString("fileSize", fileSize.getText().toString().trim())
                .putString("block", blockSize.getText().toString().trim())
                .putString("uploadLimit", uploadLimit.getText().toString().trim())
                .apply();
    }

    private TextView label(String value) {
        TextView view = text(value, 14);
        view.setPadding(0, dp(10), 0, dp(2));
        return view;
    }

    private TextView text(String value, int sp) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(sp);
        return view;
    }

    private EditText edit(String hint) {
        EditText view = new EditText(this);
        view.setHint(hint);
        view.setSingleLine(true);
        return view;
    }

    private Spinner spinner(String[] values) {
        Spinner view = new Spinner(this);
        ArrayAdapter<String> adapter = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_item, values);
        adapter.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        view.setAdapter(adapter);
        return view;
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onDestroy() {
        client.stop();
        executor.shutdownNow();
        super.onDestroy();
    }
}


