package com.tvkit.box;

import android.content.Context;

public final class HomePrefs {
    private static final String FILE = "tvkit_home";
    private HomePrefs() {}

    public static boolean is24Hour(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("hour24", true);
    }
    public static boolean showDate(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE).getBoolean("show_date", true);
    }
    public static void set24Hour(Context c, boolean v) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("hour24", v).apply();
    }
    public static void setShowDate(Context c, boolean v) {
        c.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putBoolean("show_date", v).apply();
    }
}
