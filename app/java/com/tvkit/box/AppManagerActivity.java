package com.tvkit.box;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvPage;
import com.tvkit.box.ui.TvUi;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AppManagerActivity extends Activity {
    static class AppItem {
        String label, pkg;
        boolean system, enabled;
        Drawable icon;
    }

    private TvPage page;
    private LinearLayout listBox;
    private TextView status, btnAll, btnUser, btnSys;
    private final ExecutorService pool = Executors.newFixedThreadPool(2);
    private final List<AppItem> items = new ArrayList<>();
    private int filter = 0;
    private int loadSeq = 0;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiUtil.setStatusBarBlack(this);
        page = new TvPage(this, "应用管理");
        setContentView(page.root);
        int uid = RootClient.uid();
        String note = uid == 0 ? "查看已安装应用并执行卸载、停用、强停、清数据等操作（rootd 以 root 运行）。"
                : (uid > 0 ? "当前 rootd 以 uid " + uid + " 运行（shell 退路）：会先尝试 root 操作，失败回退系统应用信息页。"
                : "未连接 rootd：会先尝试 root 操作，失败后回退系统应用信息页 / 系统卸载界面。");
        page.body.addView(TvUi.text(this, note, TvUi.MUTED, 14));
        page.body.addView(TvUi.space(this, 8));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        btnAll = TvUi.control(this, "全部");
        btnUser = TvUi.control(this, "用户应用");
        btnSys = TvUi.control(this, "系统应用");
        TextView refresh = TvUi.control(this, "刷新");
        btnAll.setOnClickListener(v -> { filter = 0; updateButtons(); renderList(); });
        btnUser.setOnClickListener(v -> { filter = 1; updateButtons(); renderList(); });
        btnSys.setOnClickListener(v -> { filter = 2; updateButtons(); renderList(); });
        refresh.setOnClickListener(v -> load());
        addFilterBtn(row, btnAll);
        addFilterBtn(row, btnUser);
        addFilterBtn(row, btnSys);
        addFilterBtn(row, refresh);
        page.body.addView(row);
        page.body.addView(TvUi.space(this, 8));
        status = TvUi.text(this, "", TvUi.MUTED, 13);
        page.body.addView(status);
        page.body.addView(TvUi.space(this, 6));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        page.body.addView(listBox);
        updateButtons();
    }

    private void addFilterBtn(LinearLayout row, TextView b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(TvUi.dp(this, 4), 0, TvUi.dp(this, 4), 0);
        b.setGravity(Gravity.CENTER);
        row.addView(b, lp);
    }

    @Override protected void onResume() { super.onResume(); load(); }

    private void updateButtons() {
        btnAll.setText((filter == 0 ? "● " : "   ") + "全部");
        btnUser.setText((filter == 1 ? "● " : "   ") + "用户应用");
        btnSys.setText((filter == 2 ? "● " : "   ") + "系统应用");
    }

    private void load() {
        final int seq = ++loadSeq;
        status.setText("加载中…");
        pool.execute(() -> {
            PackageManager pm = getPackageManager();
            List<ApplicationInfo> ais = pm.getInstalledApplications(0);
            List<AppItem> temp = new ArrayList<>();
            String self = getPackageName();
            for (ApplicationInfo ai : ais) {
                if (self.equals(ai.packageName)) continue;
                AppItem it = new AppItem();
                it.pkg = ai.packageName;
                it.label = String.valueOf(ai.loadLabel(pm));
                it.system = AppCatalog.isSystemApp(ai);
                try { it.icon = ai.loadIcon(pm); } catch (Exception ignored) {}
                int st = PackageManager.COMPONENT_ENABLED_STATE_DEFAULT;
                try { st = pm.getApplicationEnabledSetting(ai.packageName); } catch (Exception ignored) {}
                it.enabled = st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                        && st != PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER;
                temp.add(it);
            }
            java.util.Collections.sort(temp, (a, b) -> a.label.compareToIgnoreCase(b.label));
            runOnUiThread(() -> {
                if (seq != loadSeq || isFinishing()) return;
                items.clear();
                items.addAll(temp);
                renderList();
            });
        });
    }

    private void renderList() {
        listBox.removeAllViews();
        int shown = 0;
        for (AppItem it : items) {
            if (filter == 1 && it.system) continue;
            if (filter == 2 && !it.system) continue;
            shown++;
            listBox.addView(buildRow(it));
            listBox.addView(TvUi.space(this, 3));
        }
        status.setText("共 " + items.size() + " 个应用，显示 " + shown + " 个");
    }

    private View buildRow(final AppItem it) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(TvUi.dp(this, 12), TvUi.dp(this, 8), TvUi.dp(this, 12), TvUi.dp(this, 8));
        TvUi.tile(row, this);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        ImageView iv = new ImageView(this);
        if (it.icon != null) iv.setImageDrawable(it.icon);
        row.addView(iv, new LinearLayout.LayoutParams(TvUi.dp(this, 40), TvUi.dp(this, 40)));
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(TvUi.dp(this, 12), 1);
        row.addView(new View(this), gap);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        TextView name = TvUi.text(this, it.label + (it.system ? "  [系统]" : "") + (it.enabled ? "" : "  [已停用]"), TvUi.FG, 15);
        TextView pkg = TvUi.text(this, it.pkg, TvUi.MUTED, 12);
        pkg.setTypeface(Typeface.MONOSPACE);
        col.addView(name);
        col.addView(pkg);
        row.addView(col, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        row.setOnClickListener(v -> showActions(it));
        return row;
    }

    private void showActions(final AppItem it) {
        final List<String> labels = new ArrayList<>();
        final List<String> kinds = new ArrayList<>();
        Intent launch = getPackageManager().getLaunchIntentForPackage(it.pkg);
        if (launch != null) { labels.add("打开"); kinds.add("open"); }
        labels.add("应用信息"); kinds.add("info");
        labels.add("强行停止"); kinds.add("stop");
        if (!it.system) { labels.add(it.enabled ? "停用" : "启用"); kinds.add(it.enabled ? "disable" : "enable"); }
        labels.add("清除数据"); kinds.add("clear");
        if (!it.system) { labels.add("卸载"); kinds.add("uninstall"); }
        new AlertDialog.Builder(this)
                .setTitle(it.label + "（" + it.pkg + "）")
                .setItems(labels.toArray(new String[0]), (d, w) -> {
                    String kind = kinds.get(w);
                    switch (kind) {
                        case "open": {
                            try {
                                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                                startActivity(launch);
                            } catch (Exception e) { Toast.makeText(this, "打开失败：" + e.getMessage(), Toast.LENGTH_LONG).show(); }
                            break;
                        }
                        case "info": UiUtil.openAppDetails(this, it.pkg); break;
                        case "stop": AppActions.stop(this, it.pkg, it.label, this::load); break;
                        case "disable": confirmEnable(it, false); break;
                        case "enable": confirmEnable(it, true); break;
                        case "clear": AppActions.clear(this, it.pkg, it.label, this::load); break;
                        case "uninstall": AppActions.uninstall(this, it.pkg, null, it.label, this::load); break;
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    private void confirmEnable(final AppItem it, final boolean enable) {
        new AlertDialog.Builder(this)
                .setTitle(enable ? "启用应用？" : "停用应用？")
                .setMessage(enable ? ("启用 " + it.label + "。") : ("停用 " + it.label + "，其他应用可能无法正常调用它。"))
                .setPositiveButton("确定", (d, w) -> setEnabled(it, enable))
                .setNegativeButton("取消", null).show();
    }

    private void setEnabled(final AppItem it, final boolean enable) {
        new Thread(() -> {
            String out;
            try {
                out = UiUtil.stripRc(RootClient.sh("pm " + (enable ? "enable" : "disable-user") + " --user 0 " + UiUtil.shq(it.pkg))).trim();
            } catch (Exception e) { out = "失败：" + e.getMessage(); }
            boolean ok = false;
            try {
                int st = getPackageManager().getApplicationEnabledSetting(it.pkg);
                ok = enable ? (st == PackageManager.COMPONENT_ENABLED_STATE_ENABLED || st == PackageManager.COMPONENT_ENABLED_STATE_DEFAULT)
                        : (st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED || st == PackageManager.COMPONENT_ENABLED_STATE_DISABLED_USER);
            } catch (Exception ignored) {}
            final boolean fok = ok;
            final String fo = out;
            runOnUiThread(() -> {
                if (isFinishing()) return;
                if (fok) { Toast.makeText(this, enable ? "已启用" : "已停用", Toast.LENGTH_SHORT).show(); load(); }
                else {
                    Toast.makeText(this, "rootd 未成功（" + UiUtil.abbreviate(fo, 100) + "），打开系统应用信息页", Toast.LENGTH_LONG).show();
                    UiUtil.openAppDetails(this, it.pkg);
                }
            });
        }, "app-enabled").start();
    }
}
