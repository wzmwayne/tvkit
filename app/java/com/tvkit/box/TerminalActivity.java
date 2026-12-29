package com.tvkit.box;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tvkit.box.ui.TvPage;
import com.tvkit.box.ui.TvUi;

public class TerminalActivity extends Activity {
    private TvPage page;
    private EditText input;
    private TextView output;
    private TextView runBtn;
    private final StringBuilder log = new StringBuilder();
    private final Handler ui = new Handler(Looper.getMainLooper());

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        page = new TvPage(this, "终端");
        setContentView(page.root);
        page.body.addView(TvUi.text(this, "内嵌 root shell（通过 rootd 执行）。", TvUi.MUTED, 13));
        page.body.addView(TvUi.space(this, 8));
        input = TvUi.input(this, "输入命令，如 id / pm list packages");
        page.body.addView(input);
        page.body.addView(TvUi.space(this, 6));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        runBtn = TvUi.solid(this, "执行");
        runBtn.setOnClickListener(v -> exec());
        TextView clear = TvUi.control(this, "清空");
        clear.setOnClickListener(v -> { log.setLength(0); output.setText(""); });
        row.addView(runBtn);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(TvUi.dp(this, 8), 0, 0, 0);
        row.addView(clear, lp);
        page.body.addView(row);
        page.body.addView(TvUi.space(this, 10));
        output = TvUi.text(this, "输入命令后点击“执行”。", TvUi.FG, 12);
        output.setTypeface(Typeface.MONOSPACE);
        output.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        output.setLineSpacing(TvUi.dp(this, 2), 1f);
        page.body.addView(output);
        input.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_DONE || actionId == EditorInfo.IME_ACTION_GO
                    || (event != null && event.getKeyCode() == KeyEvent.KEYCODE_ENTER && event.getAction() == KeyEvent.ACTION_DOWN)) {
                exec();
                return true;
            }
            return false;
        });
    }

    private void exec() {
        String cmd = input.getText().toString().trim();
        if (cmd.isEmpty()) return;
        if (!RootClient.available()) { append("$ " + cmd + "\nrootd 未运行\n"); return; }
        input.setText("");
        runBtn.setEnabled(false);
        append("$ " + cmd + "\n");
        new Thread(() -> {
            String out;
            try { out = UiUtil.stripRc(RootClient.sh(cmd)); }
            catch (Exception e) { out = "执行失败：" + e.getMessage(); }
            if (out == null) out = "";
            final String fo = out;
            ui.post(() -> {
                if (isFinishing()) return;
                append(fo.endsWith("\n") || fo.isEmpty() ? fo : fo + "\n");
                runBtn.setEnabled(true);
                page.scroll.post(() -> page.scroll.fullScroll(View.FOCUS_DOWN));
            });
        }, "terminal-exec").start();
    }

    private void append(String s) {
        log.append(s);
        if (log.length() > 12000) log.delete(0, log.length() - 12000);
        output.setText(log.toString());
    }
}
