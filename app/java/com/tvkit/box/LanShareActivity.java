package com.tvkit.box;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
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
    private TextView taskTitle, taskMeta;
    private TextView installPermBtn, storagePermBtn;
    private View taskFill, taskRest;
    private ImageView qrView;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final List<String> recent = new ArrayList<>();
    private final SimpleDateFormat timeFmt = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiUtil.setStatusBarBlack(this);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        TvPage page = new TvPage(this, "局域网配置");
        setContentView(page.root);
        page.body.addView(TvUi.text(this, "在手机/电脑浏览器扫码或打开地址，上传 APK 安装或发送文件到 Download。上传时这里会显示进度与速度，离开本页后服务器自动关闭。", TvUi.MUTED, 14));
        boolean rd = RootClient.available();
        int rdUid = rd ? RootClient.uid() : -1;
        String modeText;
        if (!rd) {
            modeText = "当前：普通模式（未连接 rootd）。上传 APK 使用系统安装器；文件保存到 Download。";
        } else if (rdUid == 0) {
            modeText = "当前：系统模式（rootd 以 root 运行）。上传 APK 优先直接安装，失败回退系统安装器；文件优先由 rootd 保存，失败回退系统 Download。";
        } else {
            modeText = "当前：rootd 以 uid " + rdUid + " 运行（shell 退路）。会先尝试 root 方式安装/保存，失败自动回退系统安装器/MediaStore。";
        }
        page.body.addView(TvUi.text(this, modeText, TvUi.FG, 14));
        page.body.addView(TvUi.text(this, "设备名：" + DeviceNames.current(this), TvUi.MUTED, 13));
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
        info.addView(TvUi.text(this, rd
                ? "① 上传 APK：校验后先尝试 rootd 安装，失败回退系统安装器\n② 上传文件：优先保存到 Download，失败回退系统 Download"
                : "① 上传 APK：校验后打开系统安装器（需在电视确认）\n② 上传文件：保存到系统 Download", TvUi.MUTED, 14));
        info.addView(TvUi.space(this, 12));
        TextView refresh = TvUi.control(this, "刷新网络 / 重启服务");
        refresh.setOnClickListener(v -> { stopServer(); startServer(); });
        info.addView(refresh);
        if (!ApkInstaller.canRequestPackageInstalls(this)) {
            info.addView(TvUi.space(this, 6));
            installPermBtn = TvUi.control(this, "允许安装未知应用");
            installPermBtn.setOnClickListener(v -> { if (!UiUtil.openUnknownAppSources(this)) UiUtil.openNativeSettings(this); });
            info.addView(installPermBtn);
        }
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29 && !UiUtil.hasLegacyStoragePermission(this)) {
            info.addView(TvUi.space(this, 6));
            storagePermBtn = TvUi.control(this, "授予存储权限");
            storagePermBtn.setOnClickListener(v -> requestStoragePermission());
            info.addView(storagePermBtn);
            requestStoragePermission();
        }
        info.addView(TvUi.space(this, 12));
        info.addView(TvUi.text(this, "最近上传", TvUi.MUTED, 13));
        info.addView(TvUi.space(this, 4));
        recentView = TvUi.text(this, "（暂无）", TvUi.FG, 13);
        info.addView(recentView);

        // ---- current task / progress (kept above the QR block so the meta line stays visible) ----
        page.body.addView(TvUi.text(this, "当前任务", TvUi.MUTED, 13));
        page.body.addView(TvUi.space(this, 6));
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(TvUi.SURFACE);
        card.setPadding(TvUi.dp(this, 16), TvUi.dp(this, 12), TvUi.dp(this, 16), TvUi.dp(this, 12));

        taskTitle = TvUi.text(this, "空闲：等待手机上传", TvUi.FG, 17);
        card.addView(taskTitle);
        card.addView(TvUi.space(this, 10));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setBackgroundColor(TvUi.SUBTLE);
        taskFill = new View(this);
        taskFill.setBackgroundColor(TvUi.FG);
        taskRest = new View(this);
        taskRest.setBackgroundColor(TvUi.CONTROL);
        bar.addView(taskFill, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 0.001f));
        bar.addView(taskRest, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1000f));
        card.addView(bar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, TvUi.dp(this, 12)));
        card.addView(TvUi.space(this, 8));

        taskMeta = TvUi.text(this, "", TvUi.MUTED, 13);
        card.addView(taskMeta);
        page.body.addView(card);
        page.body.addView(TvUi.space(this, 16));
        page.body.addView(row);
    }

    @Override protected void onStart() { super.onStart(); startServer(); }
    @Override protected void onStop() { super.onStop(); stopServer(); }
    @Override protected void onDestroy() { super.onDestroy(); stopServer(); }

    @Override protected void onResume() {
        super.onResume();
        refreshPermissionButtons();
    }

    @Override public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        refreshPermissionButtons();
    }

    private void requestStoragePermission() {
        if (Build.VERSION.SDK_INT >= 23 && Build.VERSION.SDK_INT < 29) {
            try { requestPermissions(new String[]{Manifest.permission.WRITE_EXTERNAL_STORAGE}, 7001); } catch (Exception ignored) {}
        }
    }

    private void refreshPermissionButtons() {
        if (installPermBtn != null) installPermBtn.setVisibility(ApkInstaller.canRequestPackageInstalls(this) ? View.GONE : View.VISIBLE);
        if (storagePermBtn != null) storagePermBtn.setVisibility(UiUtil.hasLegacyStoragePermission(this) ? View.GONE : View.VISIBLE);
    }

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
            server = LanServer.acquire(getApplicationContext(), ip, PORT, new LanServer.Listener() {
                @Override public void onEvent(String kind, String name, boolean success, String message) {
                    ui.post(() -> {
                        addRecent(kind, name, success, message);
                        finishTaskView(name, success, message);
                    });
                }
                @Override public void onTaskStart(String kind, String name, long total) {
                    ui.post(() -> startTaskView(kind, name, total));
                }
                @Override public void onProgress(String kind, String name, long done, long total, long bps) {
                    ui.post(() -> updateTaskView(done, total, bps));
                }
                @Override public void onTaskPhase(String kind, String name, String phase) {
                    ui.post(() -> taskTitle.setText(label(kind) + " " + name + " · " + phase));
                }
            });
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
            LanServer.release(server);
            server = null;
        }
        if (statusView != null && !isFinishing()) statusView.setText("服务已停止");
    }

    private static String label(String kind) {
        return "app".equals(kind) ? "[应用]" : "[文件]";
    }

    private void startTaskView(String kind, String name, long total) {
        if (isFinishing()) return;
        taskTitle.setTextColor(TvUi.FG);
        taskTitle.setText(label(kind) + " " + name + " · 接收中");
        taskMeta.setText("0.0% · 0 B / " + fmt(total));
        setProgress(0);
    }

    private void updateTaskView(long done, long total, long bps) {
        if (isFinishing()) return;
        double frac = total > 0 ? Math.min(1.0, (double) done / (double) total) : 0;
        setProgress(frac);
        StringBuilder sb = new StringBuilder();
        sb.append(String.format(Locale.US, "%.1f%%", frac * 100));
        sb.append(" · ").append(fmt(done)).append(" / ").append(fmt(total));
        if (bps > 0) sb.append(" · ").append(fmt(bps)).append("/s");
        taskMeta.setText(sb.toString());
    }

    private void finishTaskView(String name, boolean ok, String message) {
        if (isFinishing()) return;
        setProgress(1);
        taskTitle.setText(ok ? "已完成：" + name : "失败：" + name);
        taskMeta.setText(UiUtil.abbreviate(message, 120));
        taskTitle.setTextColor(ok ? TvUi.SUCCESS : TvUi.DANGER);
    }

    private void setProgress(double frac) {
        if (taskFill == null || taskRest == null) return;
        float w = (float) Math.max(0.001, Math.min(1.0, frac) * 1000);
        LinearLayout.LayoutParams lp1 = (LinearLayout.LayoutParams) taskFill.getLayoutParams();
        if (lp1.weight != w) { lp1.weight = w; taskFill.setLayoutParams(lp1); }
        LinearLayout.LayoutParams lp2 = (LinearLayout.LayoutParams) taskRest.getLayoutParams();
        float w2 = Math.max(0.001f, 1000f - w);
        if (lp2.weight != w2) { lp2.weight = w2; taskRest.setLayoutParams(lp2); }
    }

    private static String fmt(long n) {
        if (n < 0) return "-";
        if (n < 1024) return n + " B";
        if (n < 1048576) return String.format(Locale.US, "%.1f KB", n / 1024.0);
        if (n < 1073741824L) return String.format(Locale.US, "%.1f MB", n / 1048576.0);
        return String.format(Locale.US, "%.2f GB", n / 1073741824.0);
    }

    private void addRecent(String kind, String name, boolean ok, String msg) {
        if (isFinishing()) return;
        String line = timeFmt.format(new Date()) + "  " + label(kind) + " " + name + " → " + (ok ? "成功" : "失败") + (ok ? "" : "：" + UiUtil.abbreviate(msg, 80));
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
