package com.tvkit.box;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvPage;
import com.tvkit.box.ui.TvUi;

public class ToolboxActivity extends Activity {
    private TvPage page;
    private String panel = "home";

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiUtil.setStatusBarBlack(this);
        page = new TvPage(this, "工具箱");
        setContentView(page.root);
        String p = getIntent() == null ? null : getIntent().getStringExtra("panel");
        if (p != null) panel = p;
        render();
    }

    @Override public void onBackPressed() {
        if (!"home".equals(panel)) { panel = "home"; render(); }
        else super.onBackPressed();
    }

    private void addRow(String label, View.OnClickListener l) {
        TextView row = TvUi.control(this, label);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(l);
        page.body.addView(row);
        page.body.addView(TvUi.space(this, 4));
    }

    private void addButton(LinearLayout row, String label, View.OnClickListener l, boolean primary) {
        TextView b = primary ? TvUi.solid(this, label) : TvUi.control(this, label);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, TvUi.dp(this, 8), 0);
        row.addView(b, lp);
    }

    private void render() {
        page.body.removeAllViews();
        switch (panel) {
            case "info": page.title.setText("系统信息"); renderInfo(); break;
            case "power": page.title.setText("电源"); renderPower(); break;
            default: panel = "home"; page.title.setText("工具箱"); renderHome(); break;
        }
    }

    private void renderHome() {
        int uid = RootClient.uid();
        String mode = uid == 0 ? "当前：系统模式（rootd 以 root 运行）"
                : (uid > 0 ? "当前：rootd 以 uid " + uid + " 运行（shell 退路，部分操作可能被拒绝）"
                : "当前：普通模式（未连接 rootd，操作会先尝试再回退/报错）");
        page.body.addView(TvUi.text(this, mode, TvUi.MUTED, 13));
        page.body.addView(TvUi.space(this, 8));
        addRow("系统信息", v -> { panel = "info"; render(); });
        addRow("应用管理", v -> startActivity(new Intent(this, AppManagerActivity.class)));
        addRow("调试与 Root", v -> startActivity(new Intent(this, DebugActivity.class)));
        addRow("日志", v -> startActivity(new Intent(this, LogsActivity.class)));
        addRow("终端", v -> startActivity(new Intent(this, TerminalActivity.class)));
        addRow("局域网配置", v -> startActivity(new Intent(this, LanShareActivity.class)));
        addRow("电源", v -> { panel = "power"; render(); });
    }

    private void renderInfo() {
        StringBuilder sb = new StringBuilder();
        sb.append("型号：").append(Build.MANUFACTURER).append(' ').append(Build.MODEL).append('\n');
        sb.append("设备：").append(Build.DEVICE).append('\n');
        sb.append("Android：").append(Build.VERSION.RELEASE).append(" / API ").append(Build.VERSION.SDK_INT).append('\n');
        sb.append("指纹：").append(Build.FINGERPRINT).append('\n');
        sb.append("内核：").append(System.getProperty("os.version")).append('\n');
        sb.append("ABI：").append(UiUtil.abiSummary()).append('\n');
        try {
            android.app.ActivityManager am = (android.app.ActivityManager) getSystemService(ACTIVITY_SERVICE);
            if (am != null) {
                android.app.ActivityManager.MemoryInfo mi = new android.app.ActivityManager.MemoryInfo();
                am.getMemoryInfo(mi);
                sb.append("内存：").append(android.text.format.Formatter.formatShortFileSize(this, mi.totalMem))
                        .append("（可用 ").append(android.text.format.Formatter.formatShortFileSize(this, mi.availMem)).append("）\n");
            }
        } catch (Exception ignored) {}
        try {
            android.os.StatFs d = new android.os.StatFs(android.os.Environment.getDataDirectory().getPath());
            sb.append("数据分区：").append(android.text.format.Formatter.formatShortFileSize(this, d.getTotalBytes()))
                    .append("（可用 ").append(android.text.format.Formatter.formatShortFileSize(this, d.getAvailableBytes())).append("）\n");
        } catch (Exception ignored) {}
        try {
            android.os.StatFs s = new android.os.StatFs("/system");
            sb.append("系统分区：").append(android.text.format.Formatter.formatShortFileSize(this, s.getTotalBytes()))
                    .append("（可用 ").append(android.text.format.Formatter.formatShortFileSize(this, s.getAvailableBytes())).append("）\n");
        } catch (Exception ignored) {}
        try {
            String out = UiUtil.stripRc(RootClient.sh("cat /proc/meminfo | head -3; echo ---; df -h /data /system 2>/dev/null; echo ---; getprop ro.board.platform"));
            sb.append("\n--- rootd 运行信息 ---\n").append(out);
        } catch (Exception e) { sb.append("\n（rootd 运行信息不可用：").append(e.getMessage()).append("）"); }
        TextView t = TvUi.text(this, sb.toString(), TvUi.FG, 14);
        t.setLineSpacing(TvUi.dp(this, 4), 1f);
        page.body.addView(t);
    }

    private void renderPower() {
        page.body.addView(TvUi.text(this, "重启 / 关机 / 进入 Recovery 会先尝试通过 rootd 执行；失败时会明确提示。", TvUi.MUTED, 14));
        page.body.addView(TvUi.space(this, 10));
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.HORIZONTAL);
        addButton(r, "重启", v -> confirm("重启设备？", "reboot"), true);
        addButton(r, "关机", v -> confirm("关机？", "reboot -p"), false);
        addButton(r, "Recovery", v -> confirm("重启到 Recovery？", "reboot recovery"), false);
        page.body.addView(r);
    }

    private void confirm(String msg, final String cmd) {
        new AlertDialog.Builder(this).setTitle(msg).setPositiveButton("确定", (d, w) -> new Thread(() -> {
            String out;
            try { out = UiUtil.stripRc(RootClient.sh(cmd)); } catch (Exception e) { out = "失败：" + e.getMessage(); }
            final String fo = out;
            runOnUiThread(() -> Toast.makeText(this, UiUtil.abbreviate(fo, 120), Toast.LENGTH_LONG).show());
        }, "power").start()).setNegativeButton("取消", null).show();
    }
}
