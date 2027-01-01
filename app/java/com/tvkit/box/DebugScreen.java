package com.tvkit.box;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvUi;

public class DebugScreen {
    private final Activity host;
    private final LinearLayout body;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private TextView status;

    public DebugScreen(Activity host, LinearLayout body) {
        this.host = host;
        this.body = body;
    }

    public void render() {
        body.removeAllViews();
        status = TvUi.text(host, statusText(), TvUi.MUTED, 14);
        body.addView(status);
        body.addView(TvUi.space(host, 12));
        boolean adb = false, permissive = false;
        try {
            String a = RootClient.sh("getprop service.adb.tcp.port; getprop persist.adb.tcp.port");
            adb = a.contains("5555");
        } catch (Exception ignored) {}
        try { permissive = RootClient.sh("getenforce").toLowerCase().contains("permissive"); } catch (Exception ignored) {}
        Switch swAdb = TvUi.toggle(host, "ADB 网络调试（5555）", adb);
        swAdb.setOnCheckedChangeListener((b, v) -> runSh(v
                ? "setprop service.adb.tcp.port 5555; setprop persist.adb.tcp.port 5555; settings put global adb_enabled 1; stop adbd; start adbd; echo OK"
                : "setprop service.adb.tcp.port -1; setprop persist.adb.tcp.port -1; settings put global adb_enabled 0; stop adbd; start adbd; echo OK"));
        body.addView(swAdb);
        body.addView(TvUi.space(host, 6));
        Switch swSe = TvUi.toggle(host, "SELinux 宽容模式", permissive);
        swSe.setOnCheckedChangeListener((b, v) -> runSh(v ? "setenforce 0; getenforce" : "setenforce 1; getenforce"));
        body.addView(swSe);
        body.addView(TvUi.space(host, 10));
        body.addView(TvUi.text(host, "会先尝试通过 rootd 执行；失败时保留实际状态并提示。", TvUi.MUTED, 13));
    }

    public void refreshStatus() {
        if (status != null) status.setText(statusText());
    }

    private String statusText() {
        int uid = RootClient.uid();
        String r = uid < 0 ? "rootd：未运行" : (uid == 0 ? "rootd：运行中（root）" : "rootd：运行中（uid " + uid + "，shell 退路）");
        String k = KeydClient.available() ? "keyd：运行中" : "keyd：未运行";
        String se = "";
        try { se = UiUtil.stripRc(RootClient.sh("getenforce")).trim(); } catch (Exception ignored) {}
        return r + " · " + k + (se.isEmpty() ? "" : " · SELinux：" + se);
    }

    private void runSh(final String cmd) {
        new Thread(() -> {
            String out;
            try { out = RootClient.sh(cmd); } catch (Exception e) { out = "失败：" + e.getMessage(); }
            final String fo = out;
            ui.post(() -> {
                if (host.isFinishing()) return;
                Toast.makeText(host, UiUtil.abbreviate(UiUtil.stripRc(fo), 120), Toast.LENGTH_LONG).show();
                render();
            });
        }, "debug-sh").start();
    }
}
