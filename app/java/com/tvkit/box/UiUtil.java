package com.tvkit.box;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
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
