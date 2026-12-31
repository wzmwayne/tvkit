package com.tvkit.box;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.Uri;
import android.provider.Settings;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

/**
 * Long-press (OK) / MENU action sheet shared by Home, All apps and System apps.
 * Pinning is stored in {@link HomePrefs}; destructive actions go through rootd when available
 * and fall back to the platform uninstall dialog otherwise.
 */
public final class AppActions {
    private AppActions() {}

    public interface Callback { void onChanged(); }

    public static void show(final Activity a, final String pkg, final String cls,
                            final String label, final Callback cb) {
        boolean system = false;
        try {
            ApplicationInfo ai = a.getPackageManager().getApplicationInfo(pkg, 0);
            system = AppCatalog.isSystemApp(ai);
        } catch (Exception ignored) {}

        final boolean pinned = HomePrefs.isPinned(a, pkg, cls);
        final List<String> items = new ArrayList<>();
        final List<String> ids = new ArrayList<>();

        if (a.getPackageManager().getLaunchIntentForPackage(pkg) != null) { items.add("打开"); ids.add("open"); }
        items.add(pinned ? "取消顶置" : "顶置到首页"); ids.add("pin");
        items.add("应用信息"); ids.add("info");
        items.add("强行停止"); ids.add("stop");
        if (!system) {
            items.add("清除数据"); ids.add("clear");
            items.add("卸载"); ids.add("uninstall");
        }

        new AlertDialog.Builder(a)
                .setTitle(label)
                .setItems(items.toArray(new String[0]), (d, w) -> {
                    String id = ids.get(w);
                    if ("open".equals(id)) {
                        open(a, pkg);
                    } else if ("pin".equals(id)) {
                        boolean now = HomePrefs.togglePinned(a, pkg, cls);
                        Toast.makeText(a, now ? "已顶置到首页：" + label : "已取消顶置：" + label, Toast.LENGTH_SHORT).show();
                        if (cb != null) cb.onChanged();
                    } else if ("info".equals(id)) {
                        openInfo(a, pkg);
                    } else if ("stop".equals(id)) {
                        exec(a, "am force-stop " + UiUtil.shq(pkg), "已强行停止 " + label, cb);
                    } else if ("clear".equals(id)) {
                        confirm(a, "清除应用数据？", "将清除 " + label + " 的全部数据，且不可恢复。",
                                "pm clear " + UiUtil.shq(pkg), cb);
                    } else if ("uninstall".equals(id)) {
                        uninstall(a, pkg, cls, label, cb);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private static void open(Activity a, String pkg) {
        try {
            Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) { Toast.makeText(a, "该应用没有启动入口", Toast.LENGTH_SHORT).show(); return; }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "打开失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static void openInfo(Activity a, String pkg) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "无法打开应用信息：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static void uninstall(final Activity a, final String pkg, final String cls,
                                  final String label, final Callback cb) {
        if (RootClient.available()) {
            new AlertDialog.Builder(a)
                    .setTitle("卸载应用？")
                    .setMessage("将为当前用户卸载 " + label + "（" + pkg + "）。应用数据会一并删除。")
                    .setPositiveButton("卸载", (d, w) -> new Thread(() -> {
                        String out;
                        try {
                            out = UiUtil.stripRc(RootClient.shTimeout(180,
                                    "pm uninstall --user 0 " + UiUtil.shq(pkg) + " 2>&1")).trim();
                        } catch (Exception e) {
                            out = "失败：" + e.getMessage();
                        }
                        final String fo = out;
                        a.runOnUiThread(() -> {
                            if (a.isFinishing()) return;
                            boolean ok = fo.toLowerCase().contains("success");
                            Toast.makeText(a, ok ? "已卸载：" + label : ("卸载失败：" + UiUtil.abbreviate(fo, 120)),
                                    Toast.LENGTH_LONG).show();
                            HomePrefs.removePackage(a, pkg);
                            if (cb != null) cb.onChanged();
                        });
                    }, "app-uninstall").start())
                    .setNegativeButton("取消", null)
                    .show();
        } else {
            try {
                Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                a.startActivity(i);
            } catch (Exception e) {
                Toast.makeText(a, "卸载失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
            }
        }
    }

    private static void confirm(final Activity a, String title, String msg, final String cmd, final Callback cb) {
        new AlertDialog.Builder(a)
                .setTitle(title).setMessage(msg)
                .setPositiveButton("确定", (d, w) -> exec(a, cmd, "已完成", cb))
                .setNegativeButton("取消", null)
                .show();
    }

    private static void exec(final Activity a, final String cmd, final String okMsg, final Callback cb) {
        if (!RootClient.available()) {
            Toast.makeText(a, "rootd 未运行，无法执行该操作", Toast.LENGTH_LONG).show();
            return;
        }
        new Thread(() -> {
            String out;
            try { out = UiUtil.stripRc(RootClient.shTimeout(180, cmd)).trim(); }
            catch (Exception e) { out = "失败：" + e.getMessage(); }
            final String fo = out;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                Toast.makeText(a, UiUtil.abbreviate(fo.isEmpty() ? okMsg : fo, 160), Toast.LENGTH_LONG).show();
                if (cb != null) cb.onChanged();
            });
        }, "app-action").start();
    }
}
