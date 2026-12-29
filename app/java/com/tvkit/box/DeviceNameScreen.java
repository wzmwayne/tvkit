package com.tvkit.box;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvUi;

public class DeviceNameScreen {
    private final Activity host;
    private final LinearLayout body;
    private final Handler ui = new Handler(Looper.getMainLooper());

    public DeviceNameScreen(Activity host, LinearLayout body) {
        this.host = host;
        this.body = body;
    }

    public void render() {
        body.removeAllViews();
        body.addView(TvUi.text(host, "给这台盒子起个名字（用于局域网识别）。", TvUi.MUTED, 14));
        body.addView(TvUi.space(host, 8));
        String cur = null;
        try { cur = Settings.Global.getString(host.getContentResolver(), "device_name"); } catch (Exception ignored) {}
        if (cur == null || cur.trim().isEmpty()) cur = "TVKit";
        final EditText e = TvUi.input(host, "设备名");
        e.setText(cur);
        body.addView(e);
        body.addView(TvUi.space(host, 8));
        TextView save = TvUi.control(host, "保存名称");
        save.setOnClickListener(v -> {
            String name = e.getText().toString().trim();
            if (name.isEmpty()) name = "TVKit";
            final String fname = name;
            new Thread(() -> {
                String out;
                try {
                    out = RootClient.sh("settings put global device_name " + UiUtil.shq(fname) + "; echo OK");
                } catch (Exception ex) {
                    try {
                        Settings.Global.putString(host.getContentResolver(), "device_name", fname);
                        out = "OK";
                    } catch (Exception ex2) { out = "失败：" + ex2.getMessage(); }
                }
                final String fo = out;
                ui.post(() -> { if (!host.isFinishing()) Toast.makeText(host, fo.contains("OK") ? "已保存" : fo, Toast.LENGTH_SHORT).show(); });
            }, "device-name").start();
        });
        body.addView(save);
    }
}
