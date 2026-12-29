package com.tvkit.box;

import android.app.Activity;
import android.content.BroadcastReceiver;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tvkit.box.ui.TvUi;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class AllAppsActivity extends Activity {
    private LinearLayout grid;
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private final List<AppEntry> apps = new ArrayList<>();
    private boolean receiverRegistered = false;
    private final BroadcastReceiver pkgReceiver = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            load();
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        setContentView(build());
        load();
    }

    @Override protected void onResume() {
        super.onResume();
        if (!receiverRegistered) {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_PACKAGE_ADDED);
            f.addAction(Intent.ACTION_PACKAGE_REMOVED);
            f.addAction(Intent.ACTION_PACKAGE_REPLACED);
            f.addAction(Intent.ACTION_PACKAGE_CHANGED);
            f.addDataScheme("package");
            registerReceiver(pkgReceiver, f);
            receiverRegistered = true;
        }
        load();
    }

    @Override protected void onPause() {
        super.onPause();
        if (receiverRegistered) {
            try { unregisterReceiver(pkgReceiver); } catch (Exception ignored) {}
            receiverRegistered = false;
        }
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_PAGE_UP || keyCode == KeyEvent.KEYCODE_BACK) { finish(); return true; }
        return super.onKeyDown(keyCode, event);
    }

    @Override public void onBackPressed() { finish(); }

    private View build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TvUi.BG);
        root.setPadding(TvUi.dp(this, 32), TvUi.dp(this, 24), TvUi.dp(this, 32), TvUi.dp(this, 24));
        root.addView(TvUi.text(this, "全部应用", TvUi.FG, 26));
        root.addView(TvUi.space(this, 16));
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(grid);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(TvUi.space(this, 10));
        root.addView(TvUi.text(this, "按翻页上键或返回键返回桌面", TvUi.MUTED, 13));
        return root;
    }

    private void load() {
        pool.execute(() -> {
            final List<AppEntry> list = AppCatalog.query(this, false);
            runOnUiThread(() -> {
                apps.clear();
                apps.addAll(list);
                renderAll();
            });
        });
    }

    private void renderAll() {
        grid.removeAllViews();
        if (apps.isEmpty()) {
            grid.addView(TvUi.text(this, "暂无可显示的应用", TvUi.MUTED, 14));
        }
        final int COLS = 6;
        View first = null;
        for (int i = 0; i < apps.size(); i += COLS) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            for (int c = 0; c < COLS; c++) {
                int idx = i + c;
                if (idx < apps.size()) {
                    View tile = buildTile(apps.get(idx));
                    if (first == null) first = tile;
                    row.addView(tile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
                } else {
                    row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, 1f));
                }
            }
            grid.addView(row);
        }
        if (apps.isEmpty()) first = null;
        grid.addView(TvUi.space(this, 12));
        TextView sys = TvUi.control(this, "系统应用");
        sys.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        sys.setOnClickListener(v -> startActivity(new Intent(this, SystemAppsActivity.class)));
        grid.addView(sys);
        if (first == null) first = sys;
        if (first != null) first.requestFocus();
    }

    private View buildTile(final AppEntry app) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(TvUi.dp(this, 8), TvUi.dp(this, 16), TvUi.dp(this, 8), TvUi.dp(this, 12));
        TvUi.tile(tile, this);

        ImageView icon = new ImageView(this);
        icon.setLayoutParams(new LinearLayout.LayoutParams(TvUi.dp(this, 64), TvUi.dp(this, 64)));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(icon);
        tile.addView(TvUi.space(this, 10));

        TextView label = TvUi.text(this, app.label, TvUi.FG, 14);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        pool.execute(() -> {
            try {
                Drawable d = getPackageManager().getActivityIcon(new ComponentName(app.pkg, app.cls));
                runOnUiThread(() -> icon.setImageDrawable(d));
            } catch (Exception ignored) {}
        });

        tile.setOnClickListener(v -> {
            Intent li = new Intent(Intent.ACTION_MAIN);
            li.addCategory(Intent.CATEGORY_LAUNCHER);
            li.setComponent(new ComponentName(app.pkg, app.cls));
            li.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try { startActivity(li); } catch (Exception ignored) {}
        });
        return tile;
    }
}
