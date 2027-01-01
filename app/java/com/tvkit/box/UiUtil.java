package com.tvkit.box;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

public final class UiUtil {
    private UiUtil() {}

    public static void openNativeSettings(Context c) {
        try {
            Intent e = new Intent().setComponent(new ComponentName("com.android.tv.settings", "com.android.tv.settings.MainSettings"));
            e.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(e);
            return;
        } catch (Exception ignored) {}
        try {
            Intent i = new Intent("android.settings.SETTINGS");
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return;
        } catch (Exception ignored) {}
        try {
            Intent lp = c.getPackageManager().getLaunchIntentForPackage("com.android.tv.settings");
            if (lp != null) { lp.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); c.startActivity(lp); }
        } catch (Exception ignored) {}
    }

    public static void openDisplaySettings(Context c) {
        try {
            Intent i = new Intent(Settings.ACTION_DISPLAY_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return;
        } catch (Exception ignored) {}
        openNativeSettings(c);
    }

    public static void openAppDetails(Context c, String pkg) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
        } catch (Exception ignored) {}
    }

    public static void setStatusBarBlack(Activity a) {
        if (Build.VERSION.SDK_INT >= 21) a.getWindow().setStatusBarColor(Color.BLACK);
    }

    public static void openWifiSettings(Context c) {
        try {
            Intent i = new Intent(Settings.ACTION_WIFI_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return;
        } catch (Exception ignored) {}
        try {
            Intent i = new Intent(Settings.ACTION_WIRELESS_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return;
        } catch (Exception ignored) {}
        openNativeSettings(c);
    }

    public static void openDateTimeSettings(Context c) {
        try {
            Intent i = new Intent(Settings.ACTION_DATE_SETTINGS);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            c.startActivity(i);
            return;
        } catch (Exception ignored) {}
        openNativeSettings(c);
    }

    public static boolean openUnknownAppSources(Context c) {
        return ApkInstaller.openUnknownSourcesSettings(c);
    }

    public static boolean hasLegacyStoragePermission(Context c) {
        if (Build.VERSION.SDK_INT >= 29) return true;
        if (Build.VERSION.SDK_INT < 23) return true;
        try {
            return c.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                    == PackageManager.PERMISSION_GRANTED;
        } catch (Exception e) {
            return false;
        }
    }

    public static String abiSummary() {
        if (Build.VERSION.SDK_INT >= 21) {
            String[] abis = Build.SUPPORTED_ABIS;
            if (abis != null && abis.length > 0) {
                StringBuilder sb = new StringBuilder();
                for (String a : abis) {
                    if (sb.length() > 0) sb.append(", ");
                    sb.append(a);
                }
                return sb.toString();
            }
        }
        String abi = Build.CPU_ABI == null ? "" : Build.CPU_ABI;
        String abi2 = Build.CPU_ABI2 == null ? "" : Build.CPU_ABI2;
        if (!abi2.isEmpty() && !abi2.equals(abi)) return abi.isEmpty() ? abi2 : abi + ", " + abi2;
        return abi;
    }

    public static String primaryAbi() {
        String all = abiSummary();
        int comma = all.indexOf(',');
        return (comma >= 0 ? all.substring(0, comma) : all).trim();
    }

    /** Legacy network summary that works on API 19+ without newer NetworkCapabilities types. */
    public static String networkSummary(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return "无法获取网络状态";
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) return "当前状态：未联网";
            String t;
            if (ni.getType() == ConnectivityManager.TYPE_WIFI) t = "Wi-Fi";
            else if (ni.getType() == ConnectivityManager.TYPE_ETHERNET) t = "有线";
            else t = "其它";
            return "当前状态：" + t + "，已连接";
        } catch (Exception e) {
            return "无法获取网络状态";
        }
    }

    public static String stripRc(String s) {
        if (s == null) return "";
        if (s.startsWith("RC=")) {
            int nl = s.indexOf('\n');
            return nl >= 0 ? s.substring(nl + 1) : "";
        }
        return s;
    }

    public static String abbreviate(String s, int n) {
        if (s == null) return "";
        s = s.replace('\n', ' ');
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    public static String shq(String s) {
        return "'" + s.replace("'", "'\\''") + "'";
    }
}
