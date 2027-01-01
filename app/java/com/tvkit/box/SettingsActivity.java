package com.tvkit.box;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.tvkit.box.ui.TvPage;
import com.tvkit.box.ui.TvUi;

public class SettingsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        UiUtil.setStatusBarBlack(this);
        TvPage p = new TvPage(this, "设置");
        setContentView(p.root);
        LinearLayout list = p.body;

        addSection(list, "连接");
        addRow(list, "网络与 Wi-Fi", v -> startActivity(new Intent(this, NetworkActivity.class)));

        addSection(list, "时间");
        addRow(list, "时间与时区", v -> startActivity(new Intent(this, TimeActivity.class)));

        addSection(list, "遥控器");
        addRow(list, "遥控器与按键", v -> startActivity(new Intent(this, KeyCalibrationActivity.class)));

        addSection(list, "设备与显示");
        addRow(list, "设备名称", v -> startActivity(new Intent(this, DeviceNameActivity.class)));
        addRow(list, "显示与画面", v -> startActivity(new Intent(this, DisplayActivity.class)));
        addRow(list, "桌面", v -> startActivity(new Intent(this, HomePrefsActivity.class)));

        addSection(list, "系统");
        addRow(list, "打开原生设置", v -> UiUtil.openNativeSettings(this));
        if (RootClient.isRoot()) {
            addRow(list, "重新运行向导", v -> openWizard());
            addRow(list, "重置已配置状态", v -> confirmReset());
        }

        addSection(list, "其他");
        addRow(list, "工具箱", v -> startActivity(new Intent(this, ToolboxActivity.class)));

        list.addView(TvUi.space(this, 10));
        list.addView(TvUi.text(this, "常用设置在这里；更多系统专属页面请使用“打开原生设置”。", TvUi.MUTED, 13));
    }

    private void addSection(LinearLayout list, String title) {
        list.addView(TvUi.space(this, 10));
        list.addView(TvUi.text(this, title, TvUi.MUTED, 13));
        list.addView(TvUi.space(this, 4));
    }

    private void addRow(LinearLayout list, String label, View.OnClickListener l) {
        TextView row = TvUi.control(this, label);
        row.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        row.setOnClickListener(l);
        list.addView(row);
        list.addView(TvUi.space(this, 4));
    }

    private void openWizard() {
        Intent i = new Intent(this, WizardActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }

    private void confirmReset() {
        new AlertDialog.Builder(this)
                .setTitle("重置已配置状态")
                .setMessage("将清除激活完成状态；下次启动或点击“重新运行向导”会重新进入激活向导。")
                .setPositiveButton("确认", (d, w) -> {
                    HomePrefs.setSetupDone(this, false);
                    boolean ok = false;
                    try {
                        android.provider.Settings.Global.putInt(getContentResolver(), android.provider.Settings.Global.DEVICE_PROVISIONED, 0);
                        android.provider.Settings.Secure.putInt(getContentResolver(), "user_setup_complete", 0);
                        android.provider.Settings.Secure.putInt(getContentResolver(), "tv_user_setup_complete", 0);
                        ok = true;
                    } catch (Exception ignored) {}
                    if (!ok) {
                        try { RootClient.sh("settings put global device_provisioned 0; settings put secure user_setup_complete 0; settings put secure tv_user_setup_complete 0"); ok = true; } catch (Exception ignored) {}
                    }
                    Toast.makeText(this, ok ? "已重置；重新启动向导" : "重置失败", Toast.LENGTH_SHORT).show();
                    openWizard();
                })
                .setNegativeButton("取消", null)
                .show();
    }
}
