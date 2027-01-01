package com.tvkit.box;

import android.content.Context;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/** Home-screen preferences: clock format, hints, and the ordered list of pinned apps. */
public final class HomePrefs {
    private static final String FILE = "tvkit_home";
    private HomePrefs() {}

    private static android.content.SharedPreferences prefs(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    public static boolean is24Hour(Context c) { return prefs(c).getBoolean("hour24", true); }
    public static void set24Hour(Context c, boolean v) { prefs(c).edit().putBoolean("hour24", v).apply(); }

    public static boolean showDate(Context c) { return prefs(c).getBoolean("show_date", true); }
    public static void setShowDate(Context c, boolean v) { prefs(c).edit().putBoolean("show_date", v).apply(); }

    /** Whether hint lines are shown on Home / All apps. Users can disable them for a quiet UI. */
    public static boolean hintsEnabled(Context c) { return prefs(c).getBoolean("hints", true); }
    public static void setHintsEnabled(Context c, boolean v) { prefs(c).edit().putBoolean("hints", v).apply(); }

    /** Local wizard-completed marker so a non-root install can never loop back into setup. */
    public static boolean setupDone(Context c) { return prefs(c).getBoolean("setup_done", false); }
    public static void setSetupDone(Context c, boolean v) { prefs(c).edit().putBoolean("setup_done", v).apply(); }

    public static String key(String pkg, String cls) { return pkg + "/" + cls; }

    /** Ordered pinned app keys ("package/activity"). */
    public static List<String> pinned(Context c) {
        List<String> out = new ArrayList<>();
        String raw = prefs(c).getString("pinned", "[]");
        try {
            JSONArray arr = new JSONArray(raw == null || raw.isEmpty() ? "[]" : raw);
            for (int i = 0; i < arr.length(); i++) {
                String s = arr.optString(i, "");
                if (s != null && !s.isEmpty() && s.indexOf('/') > 0) out.add(s);
            }
        } catch (Exception ignored) {}
        return out;
    }

    public static void setPinned(Context c, List<String> keys) {
        JSONArray arr = new JSONArray();
        for (String k : keys) if (k != null && !k.isEmpty()) arr.put(k);
        prefs(c).edit().putString("pinned", arr.toString()).apply();
    }

    public static boolean isPinned(Context c, String pkg, String cls) {
        return pinned(c).contains(key(pkg, cls));
    }

    /** @return true when the app is pinned as a result of the toggle. */
    public static boolean togglePinned(Context c, String pkg, String cls) {
        List<String> list = pinned(c);
        String k = key(pkg, cls);
        if (list.contains(k)) {
            list.remove(k);
            setPinned(c, list);
            return false;
        }
        list.add(k);
        setPinned(c, list);
        return true;
    }

    public static void unpin(Context c, String pkg, String cls) {
        List<String> list = pinned(c);
        if (list.remove(key(pkg, cls))) setPinned(c, list);
    }

    /** Drops every pin belonging to a package (used after uninstall). */
    public static void removePackage(Context c, String pkg) {
        List<String> list = pinned(c);
        boolean changed = false;
        String prefix = pkg + "/";
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).startsWith(prefix)) { list.remove(i); changed = true; }
        }
        if (changed) setPinned(c, list);
    }
}
