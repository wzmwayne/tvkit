package com.tvkit.box;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvUi;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

public class TimeScreen {
    private final Activity host;
    private final LinearLayout body;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private String selectedZone;
    private String selectedNtp;

    public TimeScreen(Activity host, LinearLayout body) {
        this.host = host;
        this.body = body;
        String tz = TimeZone.getDefault().getID();
        if (tz == null || tz.isEmpty() || "GMT".equals(tz)) tz = "Asia/Shanghai";
        selectedZone = tz;
        String ntp = "ntp.ntsc.ac.cn";
        try {
            String n = Settings.Global.getString(host.getContentResolver(), "ntp_server");
            if (n != null && !n.trim().isEmpty()) ntp = n.trim();
        } catch (Exception ignored) {}
        selectedNtp = ntp;
    }

    public void render() {
        body.removeAllViews();
        String tz = selectedZone == null || selectedZone.isEmpty() ? TimeZone.getDefault().getID() : selectedZone;
        body.addView(TvUi.text(host, "当前时区：" + tz + "　当前时间：" + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()), TvUi.MUTED, 13));
        body.addView(TvUi.space(host, 10));
        boolean autoTime = true, autoZone = true;
        try { autoTime = Settings.Global.getInt(host.getContentResolver(), "auto_time", 1) == 1; } catch (Exception ignored) {}
        try { autoZone = Settings.Global.getInt(host.getContentResolver(), "auto_time_zone", 1) == 1; } catch (Exception ignored) {}
        Switch swTime = TvUi.toggle(host, "自动确定时间", autoTime);
        swTime.setOnCheckedChangeListener((b, v) -> runSh("settings put global auto_time " + (v ? 1 : 0) + "; echo OK"));
        body.addView(swTime);
        body.addView(TvUi.space(host, 6));
        Switch swZone = TvUi.toggle(host, "自动确定时区", autoZone);
        swZone.setOnCheckedChangeListener((b, v) -> runSh("settings put global auto_time_zone " + (v ? 1 : 0) + "; echo OK"));
        body.addView(swZone);
        body.addView(TvUi.space(host, 12));
        body.addView(TvUi.text(host, "时区", TvUi.MUTED, 13));
        final String[] zones = {"Asia/Shanghai", "Asia/Hong_Kong", "Asia/Taipei", "Asia/Tokyo", "Asia/Singapore", "UTC", "Europe/London", "America/New_York", "America/Los_Angeles"};
        final String[] zoneLabels = {"中国标准时间（上海）", "香港", "台北", "东京", "新加坡", "UTC", "伦敦", "纽约", "洛杉矶"};
        for (int i = 0; i < zones.length; i++) {
            final String z = zones[i];
            TextView row = TvUi.control(host, (z.equals(tz) ? "● " : "   ") + zoneLabels[i]);
            row.setOnClickListener(v -> {
                selectedZone = z;
                runSh("setprop persist.sys.timezone " + z + "; settings put global auto_time_zone 0; echo OK");
                render();
            });
            body.addView(row);
            body.addView(TvUi.space(host, 3));
        }
        body.addView(TvUi.space(host, 8));
        body.addView(TvUi.text(host, "自动同步服务器（NTP）", TvUi.MUTED, 13));
        final String[] servers = {"ntp.ntsc.ac.cn", "ntp.aliyun.com", "time.apple.com", "pool.ntp.org"};
        final String[] serverLabels = {"国家授时中心  ntp.ntsc.ac.cn", "阿里云  ntp.aliyun.com", "Apple  time.apple.com", "公共池  pool.ntp.org"};
        for (int i = 0; i < servers.length; i++) {
            final String s = servers[i];
            TextView row = TvUi.control(host, (s.equals(selectedNtp) ? "● " : "   ") + serverLabels[i]);
            row.setOnClickListener(v -> {
                selectedNtp = s;
                runSh("settings put global ntp_server " + s + "; setprop persist.sys.ntp.server " + s + "; settings put global auto_time 1; echo OK");
                render();
            });
            body.addView(row);
            body.addView(TvUi.space(host, 3));
        }
    }

    private void runSh(final String cmd) {
        new Thread(() -> {
            String err = null;
            try { RootClient.sh(cmd); } catch (Exception e) { err = e.getMessage(); }
            if (err != null) {
                final String fe = err;
                ui.post(() -> { if (!host.isFinishing()) Toast.makeText(host, "操作失败：" + fe, Toast.LENGTH_LONG).show(); });
            }
        }, "time-sh").start();
    }
}
