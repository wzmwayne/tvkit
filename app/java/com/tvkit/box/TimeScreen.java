package com.tvkit.box;

import android.app.Activity;
import android.app.AlarmManager;
import android.content.Context;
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
        String n = readGlobal("ntp_server");
        if (n != null && !n.trim().isEmpty()) ntp = n.trim();
        selectedNtp = ntp;
    }

    private String readGlobal(String key) {
        try { return Settings.Global.getString(host.getContentResolver(), key); } catch (Exception e) { return null; }
    }

    private int readGlobalInt(String key, int def) {
        try { return Settings.Global.getInt(host.getContentResolver(), key, def); } catch (Exception e) { return def; }
    }

    public void render() {
        body.removeAllViews();
        String tz = TimeZone.getDefault().getID();
        if (tz == null || tz.isEmpty()) tz = "Asia/Shanghai";
        selectedZone = tz;
        body.addView(TvUi.text(host, "当前时区：" + tz + "　当前时间：" + new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date()), TvUi.MUTED, 13));
        body.addView(TvUi.space(host, 10));
        boolean autoTime = readGlobalInt("auto_time", 1) == 1;
        boolean autoZone = readGlobalInt("auto_time_zone", 1) == 1;
        Switch swTime = TvUi.toggle(host, "自动确定时间", autoTime);
        swTime.setOnCheckedChangeListener((b, v) -> setAutoTime(v));
        body.addView(swTime);
        body.addView(TvUi.space(host, 6));
        Switch swZone = TvUi.toggle(host, "自动确定时区", autoZone);
        swZone.setOnCheckedChangeListener((b, v) -> setAutoZone(v));
        body.addView(swZone);
        body.addView(TvUi.space(host, 12));
        body.addView(TvUi.text(host, "时区", TvUi.MUTED, 13));
        final String[] zones = {"Asia/Shanghai", "Asia/Hong_Kong", "Asia/Taipei", "Asia/Tokyo", "Asia/Singapore", "UTC", "Europe/London", "America/New_York", "America/Los_Angeles"};
        final String[] zoneLabels = {"中国标准时间（上海）", "香港", "台北", "东京", "新加坡", "UTC", "伦敦", "纽约", "洛杉矶"};
        for (int i = 0; i < zones.length; i++) {
            final String z = zones[i];
            TextView row = TvUi.control(host, (z.equals(tz) ? "● " : "   ") + zoneLabels[i]);
            row.setOnClickListener(v -> setZone(z));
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
            row.setOnClickListener(v -> setNtp(s));
            body.addView(row);
            body.addView(TvUi.space(host, 3));
        }
        body.addView(TvUi.space(host, 10));
        TextView open = TvUi.control(host, "打开系统时间设置");
        open.setOnClickListener(v -> UiUtil.openDateTimeSettings(host));
        body.addView(open);
        body.addView(TvUi.space(host, 6));
        body.addView(TvUi.text(host, "会先尝试 rootd，失败后尝试标准 API 并回读；仍未生效时请使用系统时间设置。", TvUi.MUTED, 13));
    }

    private boolean tryRoot(String cmd) {
        try { RootClient.sh(cmd); return true; } catch (Exception e) { return false; }
    }

    private void setAutoTime(boolean v) {
        boolean ok = tryRoot("settings put global auto_time " + (v ? 1 : 0) + "; echo OK") && readGlobalInt("auto_time", -1) == (v ? 1 : 0);
        if (!ok) {
            try { Settings.Global.putInt(host.getContentResolver(), "auto_time", v ? 1 : 0); } catch (Exception ignored) {}
            ok = readGlobalInt("auto_time", -1) == (v ? 1 : 0);
        }
        toast(ok ? "已保存" : "未生效：请使用系统时间设置");
        render();
    }

    private void setAutoZone(boolean v) {
        boolean ok = tryRoot("settings put global auto_time_zone " + (v ? 1 : 0) + "; echo OK") && readGlobalInt("auto_time_zone", -1) == (v ? 1 : 0);
        if (!ok) {
            try { Settings.Global.putInt(host.getContentResolver(), "auto_time_zone", v ? 1 : 0); } catch (Exception ignored) {}
            ok = readGlobalInt("auto_time_zone", -1) == (v ? 1 : 0);
        }
        toast(ok ? "已保存" : "未生效：请使用系统时间设置");
        render();
    }

    private void setZone(String z) {
        boolean ok = false;
        try {
            RootClient.sh("setprop persist.sys.timezone " + z + "; settings put global auto_time_zone 0; echo OK");
            try {
                String got = UiUtil.stripRc(RootClient.sh("getprop persist.sys.timezone")).trim();
                ok = z.equals(got);
            } catch (Exception ignored) {}
        } catch (Exception ignored) {}
        if (!ok) {
            try {
                AlarmManager am = (AlarmManager) host.getSystemService(Context.ALARM_SERVICE);
                if (am != null) am.setTimeZone(z);
                TimeZone.setDefault(null);
                ok = z.equals(TimeZone.getDefault().getID());
            } catch (Exception ignored) {}
        }
        if (ok) { try { TimeZone.setDefault(null); } catch (Exception ignored) {} }
        toast(ok ? "时区已设置为 " + z : "未生效：请使用系统时间设置");
        render();
    }

    private void setNtp(String s) {
        boolean ok = tryRoot("settings put global ntp_server " + s + "; setprop persist.sys.ntp.server " + s + "; settings put global auto_time 1; echo OK");
        if (ok) { String got = readGlobal("ntp_server"); ok = got != null && s.equals(got.trim()); }
        if (!ok) {
            try { Settings.Global.putString(host.getContentResolver(), "ntp_server", s); } catch (Exception ignored) {}
            String got = readGlobal("ntp_server");
            ok = got != null && s.equals(got.trim());
        }
        if (ok) selectedNtp = s;
        toast(ok ? "已保存" : "未生效：请使用系统时间设置");
        render();
    }

    private void toast(final String msg) {
        ui.post(() -> { if (!host.isFinishing()) Toast.makeText(host, msg, Toast.LENGTH_SHORT).show(); });
    }
}
