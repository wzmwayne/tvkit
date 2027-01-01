package com.tvkit.box;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;
import android.provider.Settings;

/** Device name that prefers the system setting when rootd is available, with a local alias fallback. */
public final class DeviceNames {
    private static final String FILE = "tvkit_local";
    private static final String KEY = "device_name";
    private DeviceNames() {}

    private static SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static String local(Context c) {
        String s = prefs(c).getString(KEY, "");
        return s == null ? "" : s.trim();
    }

    public static void setLocal(Context c, String name) {
        prefs(c).edit().putString(KEY, name == null ? "" : name.trim()).apply();
    }

    public static String system(Context c) {
        try {
            String s = Settings.Global.getString(c.getContentResolver(), "device_name");
            if (s != null && !s.trim().isEmpty()) return s.trim();
        } catch (Exception ignored) {}
        return "";
    }

    public static String current(Context c) {
        if (RootClient.isRoot()) {
            String s = system(c);
            if (!s.isEmpty()) return s;
            String l = local(c);
            if (!l.isEmpty()) return l;
        } else {
            String l = local(c);
            if (!l.isEmpty()) return l;
            String s = system(c);
            if (!s.isEmpty()) return s;
        }
        return Build.MODEL == null || Build.MODEL.isEmpty() ? "TVKit" : Build.MODEL;
    }

    /** Returns where the name was stored: "root" or "system" or "local". */
    public static String save(Context c, String name) throws Exception {
        try {
            String out = UiUtil.stripRc(RootClient.sh("settings put global device_name " + UiUtil.shq(name) + "; echo OK"));
            if (out != null && out.contains("OK") && name.equals(system(c))) {
                setLocal(c, "");
                return "root";
            }
        } catch (Exception ignored) {}
        try {
            Settings.Global.putString(c.getContentResolver(), "device_name", name);
            if (name.equals(system(c))) {
                setLocal(c, "");
                return "system";
            }
        } catch (Exception ignored) {}
        setLocal(c, name);
        if (!name.equals(local(c))) throw new Exception("保存后回读失败");
        return "local";
    }
}
