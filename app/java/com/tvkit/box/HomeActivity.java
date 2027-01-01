package com.tvkit.box;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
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
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvUi;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Home screen: big clock/date on the upper third, pinned apps centred below.
 *
 * Pinning is explicit ({@link HomePrefs#pinned}): only pinned apps are shown.
 * Up to 6 pinned apps render as a single centred row; more than 6 split into two centred rows
 * (the first row gets the extra tile when the count is odd). Long-press OK or MENU on a tile
 * unpins it.
 */
public class HomeActivity extends Activity {
    private static final int MAX_TILES = 12;

    private TextView clock, dateView, settingsBtn, hintView;
    private LinearLayout rowsBox;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService pool = Executors.newFixedThreadPool(3);
    private SimpleDateFormat timeFmt, dateFmt;
    private boolean showDate = true;
    private boolean hints = true;
    private final List<AppEntry> apps = new ArrayList<>();
    private int focusedRow = -1;
    private int rowCount = 0;
    private AppEntry focusedApp;
    private boolean suppressClick;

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
        UiUtil.setStatusBarBlack(this);
        // Normal (non-root) installs never enter the activation wizard.
        if (!isProvisioned() && RootClient.isRoot() && !HomePrefs.setupDone(this)) {
            startActivity(new Intent(this, WizardActivity.class));
            finish();
            return;
        }
        setupFormats();
        setContentView(buildRoot());
        loadApps();
    }

    private void setupFormats() {
        boolean h24 = HomePrefs.is24Hour(this);
        showDate = HomePrefs.showDate(this);
        hints = HomePrefs.hintsEnabled(this);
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
        if (hintView != null) hintView.setVisibility(hints ? View.VISIBLE : View.GONE);
        handler.post(tick);
        if (rowsBox != null) loadApps();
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
        if (keyCode == KeyEvent.KEYCODE_BACK) {
            if (!isDefaultHome()) { finish(); return true; }
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_PAGE_DOWN) {
            startActivity(new Intent(this, AllAppsActivity.class));
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MENU) {
            unpinFocused();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            event.startTracking();
            return super.onKeyDown(keyCode, event);
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_DOWN) {
            if (rowCount == 0 || focusedRow == rowCount - 1) {
                startActivity(new Intent(this, AllAppsActivity.class));
                return true;
            }
        }
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyLongPress(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER
                || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            suppressClick = true;
            unpinFocused();
            return true;
        }
        return super.onKeyLongPress(keyCode, event);
    }

    private void unpinFocused() {
        if (focusedApp == null) {
            Toast.makeText(this, "先把焦点移到一个应用上", Toast.LENGTH_SHORT).show();
            return;
        }
        final String label = focusedApp.label;
        HomePrefs.unpin(this, focusedApp.pkg, focusedApp.cls);
        Toast.makeText(this, "已取消顶置：" + label, Toast.LENGTH_SHORT).show();
        loadApps();
    }

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TvUi.BG);
        root.setPadding(TvUi.dp(this, 32), TvUi.dp(this, 24), TvUi.dp(this, 32), TvUi.dp(this, 24));

        // ---- upper third: clock + date, settings at top-right ----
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
        settingsBtn.setOnFocusChangeListener((v, hasFocus) -> {
            if (hasFocus) { focusedRow = -1; focusedApp = null; }
        });
        FrameLayout.LayoutParams slp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
        slp.setMargins(0, TvUi.dp(this, 4), TvUi.dp(this, 4), 0);
        top.addView(settingsBtn, slp);
        root.addView(top, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));

        // ---- lower two thirds: pinned tiles, centred as a block ----
        FrameLayout bottom = new FrameLayout(this);
        rowsBox = new LinearLayout(this);
        rowsBox.setOrientation(LinearLayout.VERTICAL);
        rowsBox.setGravity(Gravity.CENTER_HORIZONTAL);
        FrameLayout.LayoutParams blp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        blp.topMargin = TvUi.dp(this, 16);
        bottom.addView(rowsBox, blp);

        hintView = TvUi.text(this, "长按 OK 或按菜单键取消顶置 · 在「全部应用」里可顶置应用", TvUi.MUTED, 13);
        hintView.setGravity(Gravity.CENTER_HORIZONTAL);
        hintView.setVisibility(hints ? View.VISIBLE : View.GONE);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        bottom.addView(hintView, hlp);
        root.addView(bottom, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 2f));
        return root;
    }

    /** Resolves pinned entries against installed launcher activities, dropping stale pins. */
    private void loadApps() {
        pool.execute(() -> {
            final List<AppEntry> all = new ArrayList<>();
            all.addAll(AppCatalog.query(this, false));
            all.addAll(AppCatalog.query(this, true));
            final List<String> keys = HomePrefs.pinned(this);
            final List<AppEntry> result = new ArrayList<>();
            final List<String> kept = new ArrayList<>();
            for (String k : keys) {
                int slash = k.indexOf('/');
                if (slash <= 0) continue;
                String pkg = k.substring(0, slash);
                String cls = k.substring(slash + 1);
                for (AppEntry e : all) {
                    if (e.pkg.equals(pkg) && e.cls.equals(cls)) { result.add(e); kept.add(k); break; }
                }
            }
            if (kept.size() != keys.size()) HomePrefs.setPinned(this, kept);
            runOnUiThread(() -> {
                apps.clear();
                apps.addAll(result);
                renderRows();
            });
        });
    }

    private void renderRows() {
        rowsBox.removeAllViews();
        focusedRow = -1;
        focusedApp = null;
        int total = Math.min(MAX_TILES, apps.size());
        if (total == 0) {
            rowCount = 0;
            showEmptyState();
            settingsBtn.setNextFocusDownId(View.NO_ID);
            rowsBox.post(settingsBtn::requestFocus);
            return;
        }
        int row1, row2;
        if (total <= 6) {
            row1 = total;
            row2 = 0;
        } else {
            row1 = (total + 1) / 2;
            row2 = total - row1;
        }
        final int[] firstTileId = {View.NO_ID};
        addRow(0, row1, 0, firstTileId);
        if (row2 > 0) {
            rowsBox.addView(TvUi.space(this, 16));
            addRow(row1, row2, 1, firstTileId);
        }
        rowCount = row2 > 0 ? 2 : 1;
        if (firstTileId[0] != View.NO_ID) {
            settingsBtn.setNextFocusDownId(firstTileId[0]);
            focusFirst();
        } else {
            settingsBtn.requestFocus();
        }
    }

    private void showEmptyState() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView t = TvUi.text(this, "还没有顶置应用", TvUi.FG, 20);
        t.setGravity(Gravity.CENTER_HORIZONTAL);
        box.addView(t);
        if (hints) {
            box.addView(TvUi.space(this, 8));
            TextView s = TvUi.text(this, "在「全部应用」中长按 OK 或按菜单键 → 顶置到首页", TvUi.MUTED, 14);
            s.setGravity(Gravity.CENTER_HORIZONTAL);
            box.addView(s);
        }
        rowsBox.addView(box);
    }

    private void addRow(int start, int count, int rowIndex, int[] firstTileId) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        int missing = 6 - count;
        float left = missing / 2f;
        float right = missing - left;
        if (missing > 0) {
            row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, left));
        }
        for (int c = 0; c < count; c++) {
            View tile = buildTile(apps.get(start + c), rowIndex);
            if (firstTileId[0] == View.NO_ID) firstTileId[0] = tile.getId();
            row.addView(tile, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        }
        if (missing > 0) {
            row.addView(new View(this), new LinearLayout.LayoutParams(0, 1, right));
        }
        rowsBox.addView(row);
    }

    private View buildTile(final AppEntry app, final int rowIndex) {
        LinearLayout tile = new LinearLayout(this);
        tile.setId(View.generateViewId());
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER_HORIZONTAL);
        tile.setPadding(TvUi.dp(this, 8), TvUi.dp(this, 16), TvUi.dp(this, 8), TvUi.dp(this, 12));
        TvUi.tileWhite(tile, this);
        tile.setNextFocusUpId(settingsBtn.getId());

        ImageView icon = new ImageView(this);
        icon.setLayoutParams(new LinearLayout.LayoutParams(TvUi.dp(this, 72), TvUi.dp(this, 72)));
        icon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        tile.addView(icon);
        tile.addView(TvUi.space(this, 10));

        final TextView label = TvUi.text(this, app.label, TvUi.FG, 15);
        label.setGravity(Gravity.CENTER_HORIZONTAL);
        label.setMaxLines(1);
        label.setEllipsize(TextUtils.TruncateAt.END);
        tile.addView(label, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        tile.setOnFocusChangeListener((v, hasFocus) -> {
            label.setTextColor(hasFocus ? TvUi.BG : TvUi.FG);
            if (hasFocus) { focusedRow = rowIndex; focusedApp = app; }
        });

        pool.execute(() -> {
            try {
                Drawable d = getPackageManager().getActivityIcon(new ComponentName(app.pkg, app.cls));
                runOnUiThread(() -> icon.setImageDrawable(d));
            } catch (Exception ignored) {}
        });

        tile.setOnClickListener(v -> {
            if (suppressClick) { suppressClick = false; return; }
            Intent li = new Intent(Intent.ACTION_MAIN);
            li.addCategory(Intent.CATEGORY_LAUNCHER);
            li.setComponent(new ComponentName(app.pkg, app.cls));
            li.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED);
            try { startActivity(li); } catch (Exception ignored) {}
        });
        return tile;
    }

    private void focusFirst() {
        if (rowsBox == null || rowsBox.getChildCount() == 0) return;
        final View target = rowsBox.getChildAt(0);
        rowsBox.post(() -> { if (target.getParent() != null) target.requestFocus(); });
    }

    private boolean isDefaultHome() {
        try {
            Intent i = new Intent(Intent.ACTION_MAIN);
            i.addCategory(Intent.CATEGORY_HOME);
            android.content.pm.ResolveInfo ri = getPackageManager()
                    .resolveActivity(i, android.content.pm.PackageManager.MATCH_DEFAULT_ONLY);
            return ri != null && ri.activityInfo != null && getPackageName().equals(ri.activityInfo.packageName);
        } catch (Exception e) {
            return true;
        }
    }
}
