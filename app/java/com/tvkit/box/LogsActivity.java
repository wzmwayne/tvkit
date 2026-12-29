package com.tvkit.box;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tvkit.box.ui.TvPage;
import com.tvkit.box.ui.TvUi;

import java.util.LinkedHashMap;
import java.util.Map;

public class LogsActivity extends Activity {
    private final String[] SOURCES = {"logcat", "dmesg", "tvkeyd", "rootd"};
    private final String[] CMDS = {
            "logcat -d -t 150",
            "dmesg | tail -n 150",
            "tail -n 150 /data/local/tmp/tvkeyd.log 2>/dev/null || echo '(无日志)'",
            "tail -n 150 /data/local/tmp/tvkit-root.log 2>/dev/null || echo '(无日志)'"
    };
    private final Map<String, TextView> buttons = new LinkedHashMap<>();
    private String source = "logcat";
    private TextView output;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        TvPage page = new TvPage(this, "日志");
        setContentView(page.root);
        page.body.addView(TvUi.text(this, "选择日志来源（需要 rootd）：", TvUi.MUTED, 14));
        page.body.addView(TvUi.space(this, 8));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        for (String s : SOURCES) {
            TextView btn = TvUi.control(this, s);
            btn.setOnClickListener(v -> { source = s; updateButtons(); load(); });
            buttons.put(s, btn);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, TvUi.dp(this, 6), 0);
            row.addView(btn, lp);
        }
        TextView refresh = TvUi.control(this, "刷新");
        refresh.setOnClickListener(v -> load());
        row.addView(refresh);
        page.body.addView(row);
        page.body.addView(TvUi.space(this, 10));
        output = TvUi.text(this, "加载中…", TvUi.FG, 12);
        output.setTypeface(Typeface.MONOSPACE);
        output.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        output.setLineSpacing(TvUi.dp(this, 2), 1f);
        page.body.addView(output);
        updateButtons();
        load();
    }

    private void updateButtons() {
        for (Map.Entry<String, TextView> e : buttons.entrySet()) {
            e.getValue().setText((e.getKey().equals(source) ? "● " : "   ") + e.getKey());
        }
    }

    private void load() {
        if (!RootClient.available()) { output.setText("rootd 未运行，无法读取日志。"); return; }
        output.setText("加载中…");
        final String src = source;
        final int idx = java.util.Arrays.asList(SOURCES).indexOf(src);
        new Thread(() -> {
            String out;
            try { out = UiUtil.stripRc(RootClient.sh(CMDS[Math.max(0, idx)])); }
            catch (Exception e) { out = "读取失败：" + e.getMessage(); }
            if (out == null || out.trim().isEmpty()) out = "(无输出)";
            if (out.length() > 12000) out = out.substring(out.length() - 12000);
            final String fo = out;
            runOnUiThread(() -> { if (!isFinishing() && src.equals(source)) output.setText(fo); });
        }, "logs-load").start();
    }
}
