package com.tvkit.box;

import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;

public final class AppCatalog {
    private AppCatalog() {}

    public static boolean isSystemApp(ApplicationInfo ai) {
        return (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0
                || (ai.flags & ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) != 0;
    }

    /** Launcher apps: system==false => user apps; system==true => system apps. Excludes TVKit itself. */
    public static List<AppEntry> query(Context ctx, boolean system) {
        PackageManager pm = ctx.getPackageManager();
        Intent i = new Intent(Intent.ACTION_MAIN);
        i.addCategory(Intent.CATEGORY_LAUNCHER);
        List<ResolveInfo> ris = new ArrayList<>(pm.queryIntentActivities(i, 0));
        try {
            Intent tv = new Intent(Intent.ACTION_MAIN);
            tv.addCategory(Intent.CATEGORY_LEANBACK_LAUNCHER);
            ris.addAll(pm.queryIntentActivities(tv, 0));
        } catch (Exception ignored) {}
        LinkedHashMap<String, AppEntry> map = new LinkedHashMap<>();
        String self = ctx.getPackageName();
        for (ResolveInfo ri : ris) {
            if (ri.activityInfo == null) continue;
            String pkg = ri.activityInfo.packageName;
            if (self.equals(pkg)) continue;
            ApplicationInfo ai = ri.activityInfo.applicationInfo;
            if (ai == null) continue;
            if (isSystemApp(ai) != system) continue;
            String key = pkg + "/" + ri.activityInfo.name;
            if (!map.containsKey(key)) map.put(key, new AppEntry(String.valueOf(ri.loadLabel(pm)), pkg, ri.activityInfo.name));
        }
        List<AppEntry> list = new ArrayList<>(map.values());
        java.util.Collections.sort(list, (a, b) -> a.label.compareToIgnoreCase(b.label));
        return list;
    }
}
