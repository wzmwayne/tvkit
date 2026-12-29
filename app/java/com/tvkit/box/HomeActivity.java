package com.tvkit.box;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tvkit.box.ui.TvUi;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class HomeActivity extends Activity {
    private TextView clock, dateView, settingsBtn;
    private LinearLayout rowsBox;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private SimpleDateFormat timeFmt, dateFmt;
    private boolean showDate = true;
    private final List<AppEntry> apps = new ArrayList<>();
    private int focusedRow = -1;
    private int rowCount = 0;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            long now = System.currentTimeMillis();
            clock.setText(timeFmt.format(new Date(now)));
            dateView.setVisibility(showDate ? View.VISIBLE : View.GONE);
            if (showDate) dateView.setText(dateFmt.format(new Date(now)));
            handler.postDelayed(this, 1000);
        }
    };

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        if (!isProvisioned()) {
            startActivity(new Intent(this, WizardActivity.class));
            finish();
            return;
        }
        setupFormats();
        setContentView(buildRoot());
        loadApps(false);
    }

    private void setupFormats() {
        boolean h24 = HomePrefs.is24Hour(this);
        showDate = HomePrefs.showDate(this);
        timeFmt = new SimpleDateFormat(h24 ? "HH:mm" : "hh:mm a", Locale.getDefault());
        dateFmt = new SimpleDateFormat("M月d日 EEEE", Locale.CHINA);
    }

    private boolean isProvisioned() {
        try {
            int gp = android.provider.Settings.Global.getInt(getContentResolver(), android.provider.Settings.Global.DEVICE_PROVISIONED, 0);
            int uc = android.provider.Settings.Secure.getInt(getContentResolver(), "user_setup_complete", 0);
            return gp == 1 && uc == 1;
        } catch (Exception e) {
            return true;
        }
    }

    @Override protected void onResume() {
        super.onResume();
        setupFormats();
        handler.post(tick);
        if (rowsBox != null) loadApps(true);
    }

    @Override protected void onPause() {
        super.onPause();
        handler.removeCallbacks(tick);
    }

    @Override protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        focusFirst();
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_BACK) return true;
        if (keyCode == KeyEvent.KEYCODE_PAGE_DOWN) {
            startActivity(new Intent(this, AllAppsActivity.class));
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (rowCount == 0 || focusedRow == rowCount - 1) {
                startActivity(new Intent(this, AllAppsActivity.class));
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TvUi.BG);
        root.setPadding(TvUi.dp(this, 32), TvUi.dp(this, 24), TvUi.dp(this, 32), TvUi.dp(this, 24));

        // Top 1/3: big clock + date centered, settings at top-right.
        FrameLayout top = new FrameLayout(this);
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        clock = TvUi.text(this, "00:00", TvUi.FG, 104);
        clock.setGravity(Gravity.CENTER_HORIZONTAL);
        dateView = TvUi.text(this, "", TvUi.MUTED, 24);
        dateView.setGravity(Gravity.CENTER_HORIZONTAL);
        center.addView(clock);
        center.addView(TvUi.space(this, 6));
        center.addView(dateView);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        top.addView(center, clp);

        settingsBtn = TvUi.control(this, "设置");
        settingsBtn.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, 18);
        settingsBtn.setPadding(TvUi.dp(this, 20), TvUi.dp(this, 12), TvUi.dp(this, 20), TvUi.dp(this, 12));
        settingsBtn.setId(View.generateViewId());
        settingsBtn.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        settingsBtn.setOnFocusChangeListener((v, hasFocus) -> { if (hasFocus) focusedRow = -1; });
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        slp.setMargins(0, TvUi.dp(this, 4), TvUi.dp(this, 4), 0);
        top.addView(settingsBtn, slp);
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // Bottom 2/3: apps.
        LinearLayout bottom = new LinearLayout(this);
        bottom.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        rowsBox = new LinearLayout(this);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(rowsBox);
        bottom.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        bottom.addView(TvUi.space(this, 6));
        TextView hint = TvUi.text(this, "在第二行按下进入全部应用", TvUi.MUTED, 13);
        hint.setGravity(Gravity.CENTER_HORIZONTAL);
        bottom.addView(hint);
        root.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 2f));
        return root;
    }

    private void loadApps(final boolean keepFocus) {
        pool.execute(() -> {
            final List<AppEntry> list = AppCatalog.query(this, false);
            runOnUiThread(() -> {
                boolean same = list.size() == apps.size();
                if (same) {
                    for (int i = 0; i < list.size(); i++) {
                        if (!list.get(i).pkg.equals(apps.get(i).pkg) || !list.get(i).label.equals(apps.get(i).label)) { same = false; break; }
                    }
                }
                if (same && rowsBox.getChildCount() > 0) return;
                apps.clear();
                apps.addAll(list);
                renderRows();
            });
        });
    }

    private void renderRows() {
        rowsBox.removeAllViews();
        focusedRow = -1;
        int total = Math.min(12, apps.size());
        if (total == 0) {
            rowCount = 0;
            settingsBtn.setNextFocusDownId(View.NO_ID);
            settingsBtn.requestFocus();
            return;
        }
        int perRow = total >= 12 ? 6 : Math.min(6, (total + 1) / 2);
        int firstTileId = View.NO_ID;
        int rowIndex = 0;
        for (int start = 0; start < total; start += perRow) {
            int count = Math.min(perRow, total - start);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            int missing = 6 - count;
            float left = missing / 2f;
            float right = missing - left;
            if (missing > 0) {
                View ls = new View(this);
                row.addView(ls, new LinearLayout.LayoutParams(0, 1, left));
            }
            for (int c = 0; c < count; c++) {
                View tile = buildTile(apps.get(start + c), rowIndex);
                if (firstTileId == View.NO_ID) firstTileId = tile.getId();
                row.addView(tile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            }
            if (missing > 0) {
                View rs = new View(this);
                row.addView(rs, new LinearLayout.LayoutParams(0, 1, right));
            }
            rowsBox.addView(row);
            rowsBox.addView(TvUi.space(this, 10));
            rowIndex++;
        }
        rowCount = rowIndex;
        if (firstTileId != View.NO_ID) {
            settingsBtn.setNextFocusDownId(firstTileId);
            focusFirst();
        } else {
            settingsBtn.requestFocus();
        }
    }

    private View buildTile(final AppEntry app, final int rowIndex) {
        LinearLayout tile = new LinearLayout(this);
        tile.setId(View.generateViewId());
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(TvUi.dp(this, 8), TvUi.dp(this, 16), TvUi.dp(this, 8), TvUi.dp(this, 12));
        TvUi.tile(tile, this);
        tile.setNextFocusUpId(settingsBtn.getId());
        tile.setOnFocusChangeListener((v, hasFocus) -> { if (hasFocus) focusedRow = rowIndex; });

        ImageView icon = new ImageView(this);
        icon.setLayoutParams(new LinearLayout.LayoutParams(TvUi.dp(this, 72), TvUi.dp(this, 72)));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(icon);
        tile.addView(TvUi.space(this, 10));

        TextView label = TvUi.text(this, app.label, TvUi.FG, 15);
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

    private void focusFirst() {
        if (rowsBox != null && rowsBox.getChildCount() > 0) {
            rowsBox.getChildAt(0).requestFocus();
        }
    }
}