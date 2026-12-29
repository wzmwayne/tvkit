package com.tvkit.box;

import android.app.Activity;
import android.app.AlertDialog;
import android.graphics.Color;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvPage;
import com.tvkit.box.ui.TvUi;

public class DebugActivity extends Activity {
    private DebugScreen screen;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        TvPage p = new TvPage(this, "调试与 Root");
        setContentView(p.root);
        screen = new DebugScreen(this, p.body);
        screen.render();
        p.body.addView(TvUi.space(this, 14));
        p.body.addView(TvUi.text(this, "Root 审计与授权", TvUi.MUTED, 13));
        p.body.addView(TvUi.space(this, 6));
        TextView logBtn = TvUi.control(this, "查看 rootd 审计日志");
        logBtn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        logBtn.setOnClickListener(v -> new Thread(() -> {
            String out;
            try { out = UiUtil.stripRc(RootClient.sh("tail -n 40 /data/local/tmp/tvkit-root.log 2>/dev/null || echo '(无日志)'")); }
            catch (Exception e) { out = "失败：" + e.getMessage(); }
            final String fo = out;
            runOnUiThread(() -> new AlertDialog.Builder(this).setTitle("Root 审计日志").setMessage(UiUtil.abbreviate(fo, 1500)).setPositiveButton("关闭", null).show());
        }, "audit-log").start());
        p.body.addView(logBtn);
        p.body.addView(TvUi.space(this, 4));
        TextView resetBtn = TvUi.control(this, "重置允许列表");
        resetBtn.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        resetBtn.setOnClickListener(v -> new AlertDialog.Builder(this)
                .setTitle("重置允许列表？").setMessage("将清除除 com.tvkit.box 之外的已授权 UID。")
                .setPositiveButton("确定", (d, w) -> new Thread(() -> {
                    String out;
                    try { out = UiUtil.stripRc(RootClient.sh("rm -f /data/system/tvkit/root_policy.json; echo OK")); }
                    catch (Exception e) { out = "失败：" + e.getMessage(); }
                    final String fo = out;
                    runOnUiThread(() -> Toast.makeText(this, UiUtil.abbreviate(fo, 120), Toast.LENGTH_LONG).show());
                }, "reset-policy").start())
                .setNegativeButton("取消", null).show());
        p.body.addView(resetBtn);
    }
}
