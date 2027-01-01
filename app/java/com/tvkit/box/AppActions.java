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
import java.util.Locale;

/**
 * Long-press (OK) / MENU action sheet shared by Home, All apps and System apps.
 * Every action tries rootd first, then falls back to the system UI / standard intent;
 * failures are reported only after the fallback also fails.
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
                        stop(a, pkg, label, cb);
                    } else if ("clear".equals(id)) {
                        clear(a, pkg, label, cb);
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

    static void openInfo(Activity a, String pkg) {
        try {
            Intent i = new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS);
            i.setData(Uri.parse("package:" + pkg));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
        } catch (Exception e) {
            Toast.makeText(a, "无法打开应用信息：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private static String runRoot(String cmd) {
        try { return UiUtil.stripRc(RootClient.shTimeout(180, cmd)).trim(); }
        catch (Exception e) { return "失败：" + e.getMessage(); }
    }

    static void stop(final Activity a, final String pkg, final String label, final Callback cb) {
        new Thread(() -> {
            String out = runRoot("am force-stop " + UiUtil.shq(pkg));
            boolean ok = !out.startsWith("失败");
            if (ok) {
                String check = runRoot("pidof " + UiUtil.shq(pkg));
                if (!check.startsWith("失败")) ok = check.trim().isEmpty();
            }
            final boolean fok = ok;
            final String fo = out;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (fok) Toast.makeText(a, "已强行停止 " + label, Toast.LENGTH_SHORT).show();
                else {
                    Toast.makeText(a, "rootd 未能强行停止（" + UiUtil.abbreviate(fo, 80) + "），改在系统应用信息页操作", Toast.LENGTH_LONG).show();
                    openInfo(a, pkg);
                }
                if (cb != null) cb.onChanged();
            });
        }, "app-stop").start();
    }

    static void clear(final Activity a, final String pkg, final String label, final Callback cb) {
        new Thread(() -> {
            String out = runRoot("pm clear " + UiUtil.shq(pkg));
            boolean ok = out.toLowerCase(Locale.ROOT).contains("success");
            final boolean fok = ok;
            final String fo = out;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (fok) Toast.makeText(a, "已清除 " + label + " 的数据", Toast.LENGTH_SHORT).show();
                else {
                    Toast.makeText(a, "rootd 未能清除数据（" + UiUtil.abbreviate(fo, 80) + "），改在系统应用信息页操作", Toast.LENGTH_LONG).show();
                    openInfo(a, pkg);
                }
                if (cb != null) cb.onChanged();
            });
        }, "app-clear").start();
    }

    static void uninstall(final Activity a, final String pkg, final String cls,
                                  final String label, final Callback cb) {
        new Thread(() -> {
            String out = runRoot("pm uninstall --user 0 " + UiUtil.shq(pkg));
            boolean ok = out.toLowerCase(Locale.ROOT).contains("success");
            final boolean fok = ok;
            final String fo = out;
            a.runOnUiThread(() -> {
                if (a.isFinishing()) return;
                if (fok) {
                    Toast.makeText(a, "已卸载：" + label, Toast.LENGTH_LONG).show();
                    HomePrefs.removePackage(a, pkg);
                    if (cb != null) cb.onChanged();
                } else {
                    Toast.makeText(a, "rootd 卸载未成功（" + UiUtil.abbreviate(fo, 80) + "），转系统卸载界面", Toast.LENGTH_LONG).show();
                    try {
                        Intent i = new Intent(Intent.ACTION_DELETE, Uri.parse("package:" + pkg));
                        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                        a.startActivity(i);
                    } catch (Exception e) {
                        Toast.makeText(a, "无法打开系统卸载界面：" + e.getMessage(), Toast.LENGTH_LONG).show();
                    }
                    if (cb != null) cb.onChanged();
                }
            });
        }, "app-uninstall").start();
    }
}
