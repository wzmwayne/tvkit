package com.tvkit.box;

import android.app.Activity;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.os.Handler;
import android.os.Looper;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tvkit.box.ui.TvUi;

import java.util.LinkedHashSet;
import java.util.Set;

public class NetworkScreen {
    private final Activity host;
    private final LinearLayout body;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView netStatus, wifiMsg;
    private LinearLayout wifiList;
    private EditText wifiSsid, wifiPwd;

    public NetworkScreen(Activity host, LinearLayout body) {
        this.host = host;
        this.body = body;
    }

    public void render() {
        body.removeAllViews();
        netStatus = TvUi.text(host, netSummary(), TvUi.FG, 16);
        body.addView(netStatus);
        body.addView(TvUi.space(host, 8));
        body.addView(TvUi.text(host, "可以继续使用当前网络，或添加/更换 Wi-Fi。", TvUi.MUTED, 14));
        body.addView(TvUi.space(host, 12));
        LinearLayout btns = new LinearLayout(host);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        TextView refresh = TvUi.control(host, "刷新状态");
        refresh.setOnClickListener(v -> netStatus.setText(netSummary()));
        TextView scan = TvUi.control(host, "扫描 Wi-Fi");
        scan.setOnClickListener(v -> scanWifi());
        btns.addView(refresh);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(TvUi.dp(host, 8), 0, 0, 0);
        btns.addView(scan, lp);
        body.addView(btns);
        body.addView(TvUi.space(host, 12));
        wifiMsg = TvUi.text(host, "", TvUi.MUTED, 14);
        body.addView(wifiMsg);
        wifiList = new LinearLayout(host);
        wifiList.setOrientation(LinearLayout.VERTICAL);
        body.addView(wifiList);
        body.addView(TvUi.space(host, 12));
        body.addView(TvUi.text(host, "SSID", TvUi.MUTED, 13));
        wifiSsid = TvUi.input(host, "SSID（点上方结果会自动填入）");
        body.addView(wifiSsid);
        body.addView(TvUi.space(host, 6));
        body.addView(TvUi.text(host, "密码（开放网络留空）", TvUi.MUTED, 13));
        wifiPwd = TvUi.input(host, "密码");
        body.addView(wifiPwd);
        body.addView(TvUi.space(host, 8));
        TextView connect = TvUi.solid(host, "连接");
        connect.setOnClickListener(v -> connectWifi());
        body.addView(connect);
    }

    public void refreshStatus() {
        if (netStatus != null) netStatus.setText(netSummary());
    }

    private String netSummary() {
        ConnectivityManager cm = (ConnectivityManager) host.getSystemService(Activity.CONNECTIVITY_SERVICE);
        if (cm == null) return "无法获取网络状态";
        Network n = cm.getActiveNetwork();
        if (n == null) return "当前状态：未联网";
        NetworkCapabilities c = cm.getNetworkCapabilities(n);
        if (c == null) return "当前状态：未联网";
        boolean ok = c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED);
        String t = c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ? "Wi-Fi"
                : c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) ? "有线" : "其它";
        return "当前状态：" + t + (ok ? "，互联网可用" : "，无互联网");
    }

    private void scanWifi() {
        if (!RootClient.available()) { wifiMsg.setText("rootd 未运行，无法扫描"); return; }
        wifiMsg.setText("扫描中…");
        new Thread(() -> {
            try {
                RootClient.sh("cmd wifi start-scan");
                try { Thread.sleep(1800); } catch (InterruptedException ignored) {}
                String out = UiUtil.stripRc(RootClient.sh("cmd wifi list-scan-results"));
                final Set<String> ssids = new LinkedHashSet<>();
                for (String line : out.split("\n")) {
                    int i = line.indexOf("SSID:");
                    if (i >= 0) {
                        String rest = line.substring(i + 5).trim();
                        int comma = rest.indexOf(", ");
                        String ssid = comma > 0 ? rest.substring(0, comma) : rest;
                        if (!ssid.isEmpty()) ssids.add(ssid);
                    }
                }
                ui.post(() -> {
                    if (host.isFinishing() || wifiList == null) return;
                    wifiList.removeAllViews();
                    if (ssids.isEmpty()) {
                        wifiMsg.setText("没有扫描到网络。输出：" + UiUtil.abbreviate(out, 200));
                    } else {
                        wifiMsg.setText("扫描到 " + ssids.size() + " 个网络");
                        for (String s : ssids) {
                            TextView row = TvUi.control(host, s);
                            row.setOnClickListener(v -> wifiSsid.setText(s));
                            wifiList.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                        }
                    }
                });
            } catch (Exception e) {
                ui.post(() -> { if (wifiMsg != null) wifiMsg.setText("扫描失败：" + e.getMessage()); });
            }
        }, "wifi-scan").start();
    }

    private void connectWifi() {
        final String ssid = wifiSsid.getText().toString().trim();
        final String pwd = wifiPwd.getText().toString();
        if (ssid.isEmpty()) { wifiMsg.setText("请先填写或选择 SSID"); return; }
        if (!RootClient.available()) { wifiMsg.setText("rootd 未运行，无法连接"); return; }
        wifiMsg.setText("连接中…");
        new Thread(() -> {
            try {
                String type = pwd.isEmpty() ? "open" : "wpa2";
                String cmd = "cmd wifi connect-network " + UiUtil.shq(ssid) + " " + type + (pwd.isEmpty() ? "" : " " + UiUtil.shq(pwd));
                RootClient.sh(cmd);
                boolean ok = false;
                String last = "";
                for (int i = 0; i < 15; i++) {
                    try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
                    last = UiUtil.stripRc(RootClient.sh("cmd wifi status"));
                    String low = last.toLowerCase();
                    if (low.contains("connected") && !low.contains("disconnected")) { ok = true; break; }
                }
                final boolean fok = ok;
                final String fout = UiUtil.abbreviate(last, 300);
                ui.post(() -> {
                    if (host.isFinishing() || wifiMsg == null) return;
                    wifiMsg.setText(fok ? "已连接：" + ssid : "连接失败：" + fout);
                    if (fok && netStatus != null) netStatus.setText(netSummary());
                });
            } catch (Exception e) {
                ui.post(() -> { if (wifiMsg != null) wifiMsg.setText("连接失败：" + e.getMessage()); });
            }
        }, "wifi-connect").start();
    }
}
