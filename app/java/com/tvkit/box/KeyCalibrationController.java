package com.tvkit.box;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Rect;
import android.net.LocalSocket;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.ViewParent;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvUi;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class KeyCalibrationController {
    public interface Listener {
        void onCalibrationCompleted();
        void onCalibrationCancelled();
    }

    private static final String[] BASE_KEYS = {
            "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT", "DPAD_CENTER",
            "BACK", "HOME", "SETTINGS", "VOLUME_UP", "VOLUME_DOWN"
    };
    private static final String[] EXT_KEYS = {
            "VOLUME_MUTE", "ESCAPE", "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "DEL",
            "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12",
            "CHANNEL_UP", "CHANNEL_DOWN", "MENU", "#", "PGUP", "PGDOWN"
    };
    private static final String[] KEY_LABELS = {
            "上", "下", "左", "右", "OK", "返回", "主屏幕", "设置", "音量+", "音量-",
            "静音", "取消", "0", "1", "2", "3", "4", "5", "6", "7", "8", "9", "删除",
            "F1", "F2", "F3", "F4", "F5", "F6", "F7", "F8", "F9", "F10", "F11", "F12",
            "频道+", "频道-", "菜单", "#", "PgUp", "PgDn"
    };

    private final Activity host;
    private final LinearLayout body;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final boolean autoStart;
    private final boolean showMappingTools;
    private final Listener listener;

    private KeyMapConfig cfg;
    private String snapshot;
    private boolean calActive, calChanged, extPhase, extAsked, completed;
    private String[] calList;
    private int calIndex;
    private LocalSocket capSocket;
    private Thread capThread;
    private boolean capStopping;
    private TextView calPrompt;
    private final Map<String, TextView> calCells = new HashMap<>();
    private List<String> calListBase;
    private List<String> calListExt;
    private boolean calPrepScheduled;
    private final Set<String> calDone = new LinkedHashSet<>();
    private final Set<String> calSkipped = new LinkedHashSet<>();

    private final Runnable autoStartRunnable;

    public KeyCalibrationController(Activity host, LinearLayout body, boolean autoStart, boolean showMappingTools, Listener listener) {
        this.host = host;
        this.body = body;
        this.autoStart = autoStart;
        this.showMappingTools = showMappingTools;
        this.listener = listener;
        this.autoStartRunnable = () -> {
            if (!host.isFinishing() && !completed && cfg == null && !calActive) startCalibration();
        };
    }

    private boolean servicesOk() { return RootClient.available() && KeydClient.available(); }
    public boolean isCalActive() { return calActive; }

    public void resetAutoSchedule() {
        calPrepScheduled = false;
        ui.removeCallbacks(autoStartRunnable);
    }

    public void render() {
        if (body == null) return;
        body.removeAllViews();
        if (calActive) { renderGrid(); return; }
        if (completed) { renderCompleted(); return; }
        renderPrepare();
    }

    private void renderPrepare() {
        body.addView(TvUi.text(host, "准备开始遥控器校准", TvUi.FG, 20));
        body.addView(TvUi.space(host, 10));
        body.addView(TvUi.text(host, "请拿起遥控器，放在手边。", TvUi.MUTED, 14));
        body.addView(TvUi.space(host, 6));
        body.addView(TvUi.text(host, "必校：方向键、OK、返回、主屏幕、设置、音量+、音量-", TvUi.FG, 15));
        body.addView(TvUi.text(host, "扩展（可选）：静音、取消、数字 0-9、删除、菜单、#、PgUp、PgDn、F1-F12、频道±", TvUi.MUTED, 14));
        body.addView(TvUi.space(host, 10));
        boolean ok = servicesOk();
        if (ok) {
            body.addView(TvUi.text(host, autoStart ? "即将开始，请按屏幕提示逐个按键…" : "点击下方“开始校准”后按屏幕提示逐个按键…", TvUi.MUTED, 13));
            if (autoStart && !calPrepScheduled) {
                calPrepScheduled = true;
                ui.postDelayed(autoStartRunnable, 3000);
            }
            TextView start = TvUi.solid(host, "开始校准");
            start.setOnClickListener(v -> { if (!calActive) startCalibration(); });
            body.addView(start);
        } else {
            body.addView(TvUi.text(host, "按键服务（tvkeyd / tvrootd）暂不可用，无法开始校准。", TvUi.WARNING, 14));
        }
        if (showMappingTools) {
            body.addView(TvUi.space(host, 14));
            addMappingTools();
        }
        scrollToTop();
    }

    private void renderCompleted() {
        body.addView(TvUi.text(host, "校准已完成。", TvUi.FG, 16));
        body.addView(TvUi.text(host, "如刚才选择“恢复校准前映射”，则刚才的修改已撤销。", TvUi.MUTED, 14));
        body.addView(TvUi.space(host, 12));
        TextView again = TvUi.control(host, "重新校准");
        again.setOnClickListener(v -> { completed = false; cfg = null; calPrepScheduled = false; render(); });
        body.addView(again);
        if (showMappingTools) {
            body.addView(TvUi.space(host, 14));
            addMappingTools();
        }
        scrollToTop();
    }

    private void addMappingTools() {
        body.addView(TvUi.text(host, "当前按键映射", TvUi.MUTED, 13));
        body.addView(TvUi.space(host, 4));
        body.addView(TvUi.text(host, mappingSummary(), TvUi.FG, 13));
        body.addView(TvUi.space(host, 8));
        TextView reset = TvUi.control(host, "恢复默认映射");
        reset.setOnClickListener(v -> confirmResetDefault());
        body.addView(reset);
    }

    private String mappingSummary() {
        try {
            KeyMapConfig c = KeyMapConfig.load();
            JSONArray maps = c.root.optJSONArray("maps");
            if (maps == null || maps.length() == 0) return "当前使用原生按键行为（无自定义映射）。";
            StringBuilder sb = new StringBuilder();
            int n = maps.length();
            for (int i = 0; i < Math.min(n, 10); i++) {
                JSONObject m = maps.optJSONObject(i);
                if (m == null) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(m.optString("device", "?")).append("  ").append(m.optInt("linux_key", -1)).append(" → ").append(m.optString("name", "?"));
            }
            if (n > 10) sb.append("\n… 共 ").append(n).append(" 项");
            return sb.toString();
        } catch (Exception e) {
            return "读取映射失败：" + e.getMessage();
        }
    }

    private void confirmResetDefault() {
        new AlertDialog.Builder(host)
                .setTitle("恢复默认映射？")
                .setMessage("将清空所有自定义按键映射，恢复原生按键行为。")
                .setPositiveButton("恢复", (d, w) -> new Thread(() -> {
                    String err = null;
                    try {
                        RootClient.write(KeyMapConfig.PATH, KeyMapConfig.defaultJson());
                        KeydClient.reload();
                    } catch (Exception e) { err = e.getMessage(); }
                    final String fe = err;
                    ui.post(() -> {
                        if (host.isFinishing()) return;
                        Toast.makeText(host, fe == null ? "已恢复默认映射" : "恢复失败：" + fe, Toast.LENGTH_LONG).show();
                        if (!calActive) render();
                    });
                }, "reset-keymap").start())
                .setNegativeButton("取消", null)
                .show();
    }

    private void startCalibration() {
        if (!servicesOk()) {
            Toast.makeText(host, "服务不可用，无法校准", Toast.LENGTH_LONG).show();
            calPrepScheduled = true;
            return;
        }
        try {
            cfg = KeyMapConfig.load();
            snapshot = cfg.toJson();
            try { RootClient.write(KeyMapConfig.DATA_DIR + "/keymap.backup." + System.currentTimeMillis() + ".json", snapshot); } catch (Exception ignored) {}
            calListBase = new ArrayList<>();
            for (String k : BASE_KEYS) calListBase.add(k);
            calListExt = new ArrayList<>();
            for (String k : EXT_KEYS) calListExt.add(k);
            extPhase = false; extAsked = false; calIndex = 0; calChanged = false;
            completed = false; calPrepScheduled = true;
            calDone.clear(); calSkipped.clear();
            calList = calListBase.toArray(new String[0]);
            if (!openCapture()) { Toast.makeText(host, "无法连接 keyd", Toast.LENGTH_LONG).show(); return; }
            calActive = true;
            render();
        } catch (Exception e) {
            Toast.makeText(host, "校准启动失败：" + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    private boolean openCapture() {
        try {
            capSocket = KeydClient.openCapture();
            final BufferedReader r = new BufferedReader(new InputStreamReader(capSocket.getInputStream(), StandardCharsets.UTF_8));
            capStopping = false;
            capThread = new Thread(() -> {
                try {
                    String line;
                    while (!capStopping && (line = r.readLine()) != null) {
                        final KeyMapConfig.Cap c = KeyMapConfig.parseCapture(line);
                        if (c != null) ui.post(() -> { if (!host.isFinishing()) onCaptured(c); });
                    }
                } catch (Exception ignored) {}
            }, "key-capture");
            capThread.start();
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private void stopCapture() {
        capStopping = true;
        try { if (capSocket != null) capSocket.close(); } catch (Exception ignored) {}
        capSocket = null;
        Thread t = capThread; capThread = null;
        if (t != null) t.interrupt();
    }

    public void destroy() {
        ui.removeCallbacks(autoStartRunnable);
        stopCapture();
    }

    private String[] allKeys() {
        List<String> all = new ArrayList<>(calListBase == null ? new ArrayList<String>() : calListBase);
        if (calListExt != null) all.addAll(calListExt);
        return all.toArray(new String[0]);
    }

    private String labelFor(String key) {
        String[] all = allKeys();
        for (int i = 0; i < all.length; i++) if (all[i].equals(key)) return KEY_LABELS[i];
        return key;
    }

    private void renderGrid() {
        calCells.clear();
        if (calIndex >= calList.length) return;
        String current = calList[calIndex];
        calPrompt = TvUi.text(host, "请按：" + labelFor(current), TvUi.FG, 22);
        body.addView(calPrompt);
        body.addView(TvUi.space(host, 4));
        body.addView(TvUi.text(host, extPhase
                ? "每按一个键立即写入并生效。按上键跳过当前键；长按菜单键取消并恢复。"
                : "每按一个键立即写入并生效。按菜单键跳过当前键；长按菜单键取消并恢复。", TvUi.MUTED, 13));
        body.addView(TvUi.space(host, 10));
        body.addView(buildCellRows(calListBase.toArray(new String[0]), true));
        body.addView(TvUi.space(host, 10));
        body.addView(TvUi.text(host, "扩展", TvUi.MUTED, 13));
        body.addView(buildCellRows(calListExt.toArray(new String[0]), extPhase));
        String[] all = allKeys();
        for (int i = 0; i < all.length; i++) {
            TextView c = calCells.get(all[i]);
            if (c == null) continue;
            String lbl = labelFor(all[i]);
            if (all[i].equals(current)) {
                c.setText("▶ " + lbl);
                c.setBackgroundColor(TvUi.FG);
                c.setTextColor(TvUi.BG);
            } else if (calDone.contains(all[i])) {
                c.setBackgroundColor(TvUi.SUBTLE);
                c.setTextColor(TvUi.SUCCESS);
            } else if (calSkipped.contains(all[i])) {
                c.setBackgroundColor(TvUi.SUBTLE);
                c.setTextColor(TvUi.WARNING);
            } else {
                c.setBackgroundColor(TvUi.SUBTLE);
                c.setTextColor(TvUi.MUTED);
            }
            if (!all[i].equals(current) && !lbl.contentEquals(c.getText())) c.setText(lbl);
        }
        scrollToKey(current);
    }

    /** Keeps the key being calibrated visible: the grid can be taller than the screen. */
    private void scrollToKey(final String key) {
        final ScrollView sc = findScroll();
        final TextView target = calCells.get(key);
        if (sc == null || target == null) return;
        sc.post(() -> {
            if (host.isFinishing() || target.getParent() == null) return;
            int height = sc.getHeight();
            if (height <= 0) return;
            Rect r = new Rect();
            target.getDrawingRect(r);
            try { sc.offsetDescendantRectToMyCoords(target, r); } catch (Exception e) { return; }
            int margin = TvUi.dp(host, 28);
            int top = sc.getScrollY();
            int want = top;
            if (r.top < top + margin) want = r.top - margin;
            else if (r.bottom > top + height - margin) want = r.bottom - height + margin;
            if (want == top) return;
            int max = Math.max(0, body.getHeight() - height);
            if (want < 0) want = 0;
            if (want > max) want = max;
            sc.smoothScrollTo(0, want);
        });
    }

    private void scrollToTop() {
        final ScrollView sc = findScroll();
        if (sc == null) return;
        sc.post(() -> { if (!host.isFinishing()) sc.smoothScrollTo(0, 0); });
    }

    private ScrollView findScroll() {
        ViewParent p = body == null ? null : body.getParent();
        while (p != null) {
            if (p instanceof ScrollView) return (ScrollView) p;
            p = p.getParent();
        }
        return null;
    }

    private View buildCellRows(String[] keys, boolean include) {
        LinearLayout grp = new LinearLayout(host);
        grp.setOrientation(LinearLayout.VERTICAL);
        final int COLS = 6;
        for (int i = 0; i < keys.length; i += COLS) {
            LinearLayout row = new LinearLayout(host);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (int c = 0; c < COLS; c++) {
                int idx = i + c;
                TextView cell = TvUi.text(host, "", TvUi.MUTED, 13);
                cell.setGravity(Gravity.CENTER);
                cell.setPadding(0, TvUi.dp(host, 10), 0, TvUi.dp(host, 10));
                if (idx < keys.length) {
                    String k = keys[idx];
                    cell.setText(labelFor(k));
                    cell.setBackgroundColor(TvUi.SUBTLE);
                    cell.setTextColor(TvUi.MUTED);
                    calCells.put(k, cell);
                } else {
                    cell.setBackgroundColor(TvUi.BG);
                }
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMargins(TvUi.dp(host, 2), TvUi.dp(host, 2), TvUi.dp(host, 2), TvUi.dp(host, 2));
                row.addView(cell, lp);
            }
            grp.addView(row);
        }
        return grp;
    }

    private void onCaptured(KeyMapConfig.Cap c) {
        if (!calActive || c.value != 1) return;
        if (calIndex >= calList.length) return;
        String target = calList[calIndex];
        if (extPhase && c.code == 103) { skipCurrentKey(); return; }
        String type, name;
        if ("HOME".equals(target)) { type = "action"; name = "home"; }
        else if ("SETTINGS".equals(target)) { type = "action"; name = "open_settings"; }
        else {
            type = "key";
            if ("#".equals(target)) name = "POUND";
            else if ("PGUP".equals(target)) name = "PAGE_UP";
            else if ("PGDOWN".equals(target)) name = "PAGE_DOWN";
            else name = target;
        }
        cfg.addMap(c.dev, c.code, type, name);
        try {
            cfg.save();
            calChanged = true;
        } catch (Exception e) {
            try { cfg = KeyMapConfig.load(); } catch (Exception ignored) {}
            Toast.makeText(host, "写入失败：" + e.getMessage() + "（请重按此键）", Toast.LENGTH_LONG).show();
            return;
        }
        calDone.add(target);
        calSkipped.remove(target);
        advanceCalibration();
    }

    private void skipCurrentKey() {
        if (!calActive) return;
        if (calIndex < calList.length) {
            calSkipped.add(calList[calIndex]);
            calDone.remove(calList[calIndex]);
        }
        advanceCalibration();
    }

    private void advanceCalibration() {
        calIndex++;
        if (calIndex >= calList.length) {
            if (!extPhase && !extAsked) {
                extAsked = true;
                stopCapture();
                calActive = false;
                new AlertDialog.Builder(host)
                        .setTitle("继续校准扩展按键？")
                        .setMessage("扩展键包括：静音、取消、数字 0-9、删除、菜单、#、PgUp、PgDn、F1-F12、频道±。跳过的键保持原生行为。")
                        .setPositiveButton("继续校准", (d, w) -> {
                            calList = calListExt.toArray(new String[0]);
                            extPhase = true; calIndex = 0;
                            if (openCapture()) { calActive = true; render(); } else { render(); }
                        })
                        .setNegativeButton("跳过", (d, w) -> finishCalibration())
                        .setCancelable(false)
                        .show();
                return;
            }
            finishCalibration();
            return;
        }
        render();
    }

    private void finishCalibration() {
        stopCapture();
        calActive = false;
        extPhase = false;
        if (calChanged) {
            askRestoreThenAdvance();
        } else {
            afterDone();
        }
    }

    private void askRestoreThenAdvance() {
        new AlertDialog.Builder(host)
                .setTitle("是否恢复校准前的映射？")
                .setMessage("选择“恢复”会撤销本次校准写入的按键映射；选择“保留”则保留。")
                .setPositiveButton("恢复", (d, w) -> {
                    try { if (snapshot != null) { RootClient.write(KeyMapConfig.PATH, snapshot); KeydClient.reload(); } } catch (Exception ignored) {}
                    calChanged = false;
                    Toast.makeText(host, "已恢复校准前映射", Toast.LENGTH_SHORT).show();
                    afterDone();
                })
                .setNegativeButton("保留", (d, w) -> {
                    calChanged = false;
                    afterDone();
                })
                .setCancelable(false)
                .show();
    }

    private void afterDone() {
        calChanged = false;
        completed = true;
        calPrepScheduled = true;
        if (listener != null) listener.onCalibrationCompleted();
        else render();
    }

    public void cancel() {
        if (!calActive) return;
        stopCapture();
        calActive = false;
        if (calChanged && snapshot != null) {
            try { RootClient.write(KeyMapConfig.PATH, snapshot); KeydClient.reload(); } catch (Exception ignored) {}
        }
        calChanged = false;
        cfg = null;
        completed = false;
        calPrepScheduled = true;
        Toast.makeText(host, "已取消校准", Toast.LENGTH_SHORT).show();
        if (listener != null) listener.onCalibrationCancelled();
        else render();
    }

    public boolean handleKeyDown(int keyCode, KeyEvent event) {
        if (calActive && keyCode == KeyEvent.KEYCODE_MENU) {
            event.startTracking();
            return true;
        }
        return false;
    }

    public boolean handleKeyLongPress(int keyCode, KeyEvent event) {
        if (calActive && keyCode == KeyEvent.KEYCODE_MENU) {
            cancel();
            return true;
        }
        return false;
    }

    public boolean handleKeyUp(int keyCode, KeyEvent event) {
        if (calActive && keyCode == KeyEvent.KEYCODE_MENU) {
            String target = calIndex < calList.length ? calList[calIndex] : "";
            if ("MENU".equals(target)) {
                int sc = event.getScanCode();
                if (sc > 0) {
                    cfg.addMap("*", sc, "key", "MENU");
                    try {
                        cfg.save();
                        calChanged = true;
                    } catch (Exception e) {
                        try { cfg = KeyMapConfig.load(); } catch (Exception ignored) {}
                        Toast.makeText(host, "写入失败：" + e.getMessage() + "（请重按此键）", Toast.LENGTH_LONG).show();
                        return true;
                    }
                    calDone.add(target);
                    calSkipped.remove(target);
                    advanceCalibration();
                }
                return true;
            }
            skipCurrentKey();
            return true;
        }
        return false;
    }
}