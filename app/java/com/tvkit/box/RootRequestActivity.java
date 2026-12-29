package com.tvkit.box;

import android.app.Activity;
import android.os.Bundle;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvUi;

public class RootRequestActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        final int uid = getIntent().getIntExtra("uid", -1);
        final String pkg = getIntent().getStringExtra("pkg");
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TvUi.BG);
        root.setPadding(TvUi.dp(this, 32), TvUi.dp(this, 24), TvUi.dp(this, 32), TvUi.dp(this, 24));
        root.addView(TvUi.text(this, "Root 请求", TvUi.FG, 24));
        root.addView(TvUi.space(this, 12));
        root.addView(TvUi.text(this, "应用：" + (pkg == null ? "unknown" : pkg) + " (uid " + uid + ")", TvUi.FG, 16));
        root.addView(TvUi.space(this, 6));
        root.addView(TvUi.text(this, "该应用请求超级用户权限。", TvUi.MUTED, 14));
        root.addView(TvUi.space(this, 16));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        TextView allow = TvUi.solid(this, "允许");
        allow.setOnClickListener(v -> {
            new Thread(() -> {
                try { RootClient.allowUid(uid); } catch (Exception ignored) {}
                runOnUiThread(() -> { Toast.makeText(this, "已允许", Toast.LENGTH_SHORT).show(); finish(); });
            }).start();
        });
        TextView deny = TvUi.control(this, "拒绝");
        deny.setOnClickListener(v -> {
            new Thread(() -> {
                try { RootClient.denyUid(uid); } catch (Exception ignored) {}
                runOnUiThread(() -> { Toast.makeText(this, "已拒绝", Toast.LENGTH_SHORT).show(); finish(); });
            }).start();
        });
        row.addView(allow);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(TvUi.dp(this, 8), 0, 0, 0);
        row.addView(deny, lp);
        root.addView(row);
        setContentView(root);
    }
}
