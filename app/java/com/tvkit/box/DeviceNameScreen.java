package com.tvkit.box;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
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
        boolean root = RootClient.isRoot();
        body.addView(TvUi.text(host, "给这台设备起个名字（用于局域网识别）。", TvUi.MUTED, 14));
        if (!root) {
            body.addView(TvUi.text(host, "当前会先尝试 rootd / 系统设置写入并回读；不可用时保存在 TVKit 本地，不改系统设备名。", TvUi.MUTED, 13));
        }
        body.addView(TvUi.space(host, 8));
        final EditText e = TvUi.input(host, "设备名");
        e.setText(DeviceNames.current(host));
        body.addView(e);
        body.addView(TvUi.space(host, 8));
        TextView save = TvUi.control(host, "保存名称");
        save.setOnClickListener(v -> {
            String name = e.getText().toString().trim();
            if (name.isEmpty()) name = "TVKit";
            final String fname = name;
            new Thread(() -> {
                String msg;
                try {
                    String where = DeviceNames.save(host, fname);
                    if ("root".equals(where)) msg = "已保存（rootd）";
                    else if ("system".equals(where)) msg = "已保存（系统设置）";
                    else msg = "已保存到 TVKit 本地（系统设备名未修改）";
                } catch (Exception ex) { msg = "失败：" + ex.getMessage(); }
                final String fo = msg;
                ui.post(() -> { if (!host.isFinishing()) Toast.makeText(host, fo, Toast.LENGTH_SHORT).show(); });
            }, "device-name").start();
        });
        body.addView(save);
    }
}
