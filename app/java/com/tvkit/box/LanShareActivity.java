package com.tvkit.box;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tvkit.box.ui.TvPage;
import com.tvkit.box.ui.TvUi;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;

public class LanShareActivity extends Activity {
    public static final int PORT = 8067;
    private LanServer server;
    private TextView statusView, urlView, recentView;
    private ImageView qrView;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<String> recent = new ArrayList<>();
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TvPage page = new TvPage(this, "局域网配置");
        setContentView(page.root);
        page.body.addView(TvUi.text(this, "在手机/电脑浏览器扫码或打开地址，上传 APK 安装或发送文件到 Download。离开本页后服务器自动关闭。", TvUi.MUTED, 14));
        page.body.addView(TvUi.space(this, 14));

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout qrWrap = new LinearLayout(this);
        qrWrap.setOrientation(LinearLayout.VERTICAL);
        qrWrap.setGravity(Gravity.CENTER);
        qrView = new ImageView(this);
        qrView.setBackgroundColor(Color.WHITE);
        int pad = TvUi.dp(this, 12);
        qrView.setPadding(pad, pad, pad, pad);
        qrView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qrWrap.addView(qrView, new LinearLayout.LayoutParams(TvUi.dp(this, 300), TvUi.dp(this, 300)));
        row.addView(qrWrap);

        LinearLayout info = new LinearLayout(this);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.setMargins(TvUi.dp(this, 24), 0, 0, 0);
        row.addView(info, ilp);

        statusView = TvUi.text(this, "启动中…", TvUi.FG, 18);
        info.addView(statusView);
        info.addView(TvUi.space(this, 8));
        urlView = TvUi.text(this, "", TvUi.FG, 20);
        urlView.setTypeface(Typeface.MONOSPACE);
        urlView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        info.addView(urlView);
        info.addView(TvUi.space(this, 10));
        info.addView(TvUi.text(this, "① 上传 APK：校验后通过 rootd 安装\n② 上传文件：保存到 /sdcard/Download", TvUi.MUTED, 14));
        info.addView(TvUi.space(this, 12));
        TextView refresh = TvUi.control(this, "刷新网络 / 重启服务");
        refresh.setOnClickListener(v -> { stopServer(); startServer(); });
        info.addView(refresh);
        info.addView(TvUi.space(this, 12));
        info.addView(TvUi.text(this, "最近上传", TvUi.MUTED, 13));
        info.addView(TvUi.space(this, 4));
        recentView = TvUi.text(this, "（暂无）", TvUi.FG, 13);
        info.addView(recentView);

        page.body.addView(row);
    }

    @Override protected void onStart() { super.onStart(); startServer(); }
    @Override protected void onStop() { super.onStop(); stopServer(); }
    @Override protected void onDestroy() { super.onDestroy(); stopServer(); }

    private void startServer() {
        if (server != null) return;
        String ip = findLanIp();
        if (ip == null) {
            statusView.setText("未连接局域网（请先连接 Wi-Fi 或插入网线）");
            urlView.setText("");
            qrView.setImageDrawable(null);
            return;
        }
        final String url = "http://" + ip + ":" + PORT + "/";
        try {
            server = new LanServer(getApplicationContext(), ip, PORT, (kind, name, ok, msg) -> ui.post(() -> addRecent(kind, name, ok, msg)));
            server.start();
            statusView.setText("服务运行中（端口 " + PORT + "）");
            urlView.setText(url);
            try { qrView.setImageBitmap(QrBitmap.encode(url, 560)); } catch (Exception e) { qrView.setImageDrawable(null); }
        } catch (Exception e) {
            server = null;
            statusView.setText("启动失败：" + e.getMessage());
            urlView.setText("");
            qrView.setImageDrawable(null);
        }
    }

    private void stopServer() {
        if (server != null) {
            server.stop();
            server = null;
        }
        if (statusView != null && !isFinishing()) statusView.setText("服务已停止");
    }

    private void addRecent(String kind, String name, boolean ok, String msg) {
        if (isFinishing()) return;
        String line = timeFmt.format(new Date()) + "  " + (kind.equals("app") ? "[应用] " : "[文件] ") + name + " → " + (ok ? "成功" : "失败") + (ok ? "" : "：" + UiUtil.abbreviate(msg, 80));
        recent.add(0, line);
        while (recent.size() > 8) recent.remove(recent.size() - 1);
        StringBuilder sb = new StringBuilder();
        for (String s : recent) { if (sb.length() > 0) sb.append('\n'); sb.append(s); }
        recentView.setText(sb.toString());
    }

    private static String findLanIp() {
        List<String> all = new ArrayList<>();
        List<String> preferred = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) continue;
                String n = ni.getName() == null ? "" : ni.getName();
                for (InetAddress ia : Collections.list(ni.getInetAddresses())) {
                    if (!(ia instanceof Inet4Address)) continue;
                    if (!ia.isSiteLocalAddress()) continue;
                    String ip = ia.getHostAddress();
                    all.add(ip);
                    if (n.startsWith("wlan") || n.startsWith("eth") || n.startsWith("en")) preferred.add(ip);
                }
            }
        } catch (Exception ignored) {}
        if (!preferred.isEmpty()) return preferred.get(0);
        return all.isEmpty() ? null : all.get(0);
    }
}
