package com.tvkit.box;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.tvkit.box.ui.TvUi;

public class WizardActivity extends Activity {
    private static final int STEP_INTRO = 0, STEP_CAL = 1, STEP_NET = 2, STEP_TIME = 3,
            STEP_NAME = 4, STEP_DEBUG = 5, STEP_FINISH = 6;

    private int step = STEP_INTRO;
    private TextView titleView;
    private LinearLayout body;
    private LinearLayout footer;
    private TextView btnPrev, btnNext;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private KeyCalibrationController calController;
    private boolean introScheduled;
    private boolean calAvailable, debugAvailable;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        if (!RootClient.isRoot()) {
            Intent i = new Intent(this, HomeActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
            startActivity(i);
            finish();
            return;
        }
        calAvailable = RootClient.available() && KeydClient.available();
        debugAvailable = RootClient.available();
        UiUtil.setStatusBarBlack(this);
        setContentView(buildRoot());
        calController = new KeyCalibrationController(this, body, true, false, new KeyCalibrationController.Listener() {
            @Override public void onCalibrationCompleted() {
                if (step == STEP_CAL) { step = STEP_NET; render(); }
            }
            @Override public void onCalibrationCancelled() {
                if (step == STEP_CAL) render();
            }
        });
        String extra = getIntent() == null ? null : getIntent().getStringExtra("goto");
        if ("calibration".equals(extra)) step = STEP_CAL;
        else if ("network".equals(extra)) step = STEP_NET;
        else if ("locale".equals(extra) || "time".equals(extra)) step = STEP_TIME;
        else if ("name".equals(extra)) step = STEP_NAME;
        else if ("debug".equals(extra)) step = STEP_DEBUG;
        else if ("finish".equals(extra)) step = STEP_FINISH;
        if ((step == STEP_CAL && !calAvailable) || (step == STEP_DEBUG && !debugAvailable)) {
            step = nextStep(STEP_INTRO);
        }
        render();
    }

    @Override protected void onDestroy() {
        super.onDestroy();
        if (calController != null) calController.destroy();
    }

    @Override public void onBackPressed() {
        if (step == STEP_CAL && calController != null && calController.isCalActive()) {
            calController.cancel();
            return;
        }
        if (step > STEP_INTRO) {
            int p = prevStep(step);
            if (p == step) finish(); else { step = p; render(); }
        } else finish();
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (step == STEP_CAL && calController != null && calController.handleKeyDown(keyCode, event)) return true;
        return super.onKeyDown(keyCode, event);
    }

    @Override public boolean onKeyLongPress(int keyCode, KeyEvent event) {
        if (step == STEP_CAL && calController != null && calController.handleKeyLongPress(keyCode, event)) return true;
        return super.onKeyLongPress(keyCode, event);
    }

    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (step == STEP_CAL && calController != null && calController.handleKeyUp(keyCode, event)) return true;
        return super.onKeyUp(keyCode, event);
    }

    private View buildRoot() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TvUi.BG);
        root.setPadding(TvUi.dp(this, 32), TvUi.dp(this, 24), TvUi.dp(this, 32), TvUi.dp(this, 24));

        titleView = TvUi.text(this, "", TvUi.FG, 26);
        root.addView(titleView);
        root.addView(TvUi.space(this, 16));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        root.addView(TvUi.space(this, 12));

        footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setGravity(android.view.Gravity.END);
        btnPrev = TvUi.control(this, "上一步");
        btnPrev.setOnClickListener(v -> { if (step > STEP_INTRO) { step = prevStep(step); render(); } });
        btnNext = TvUi.solid(this, "下一步");
        btnNext.setOnClickListener(v -> onNext());
        footer.addView(btnPrev);
        footer.addView(TvUi.space(this, 1));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(TvUi.dp(this, 8), 0, 0, 0);
        footer.addView(btnNext, nlp);
        root.addView(footer);
        return root;
    }

    private void onNext() {
        if (step == STEP_CAL && calController != null && calController.isCalActive()) return;
        if (step == STEP_FINISH) { finishProvision(); return; }
        step = nextStep(step);
        render();
    }

    private int nextStep(int s) {
        int n = s + 1;
        while (n <= STEP_FINISH) {
            if (n == STEP_CAL && !calAvailable) { n++; continue; }
            if (n == STEP_DEBUG && !debugAvailable) { n++; continue; }
            return n;
        }
        return STEP_FINISH;
    }

    private int prevStep(int s) {
        int n = s - 1;
        while (n >= STEP_INTRO) {
            if (n == STEP_CAL && !calAvailable) { n--; continue; }
            if (n == STEP_DEBUG && !debugAvailable) { n--; continue; }
            return n;
        }
        return STEP_INTRO;
    }

    private void render() {
        if (step != STEP_INTRO) introScheduled = false;
        if (step != STEP_CAL && calController != null) calController.resetAutoSchedule();
        body.removeAllViews();
        btnPrev.setVisibility(step == STEP_INTRO ? View.GONE : View.VISIBLE);
        btnNext.setVisibility(View.VISIBLE);
        switch (step) {
            case STEP_INTRO: renderIntro(); break;
            case STEP_CAL:
                titleView.setText("遥控器校准");
                calController.render();
                break;
            case STEP_NET:
                titleView.setText("网络");
                new NetworkScreen(this, body).render();
                break;
            case STEP_TIME:
                titleView.setText("时间");
                new TimeScreen(this, body).render();
                break;
            case STEP_NAME:
                titleView.setText("设备名称");
                new DeviceNameScreen(this, body).render();
                break;
            case STEP_DEBUG:
                titleView.setText("调试与 Root");
                new DebugScreen(this, body).render();
                break;
            case STEP_FINISH: renderFinish(); break;
        }
        if (step == STEP_CAL && calController != null && calController.isCalActive()) {
            btnPrev.setVisibility(View.GONE);
            btnNext.setVisibility(View.GONE);
        }
        btnNext.setText(step == STEP_FINISH ? "完成" : "下一步");
        if (step == STEP_CAL && calController != null && !calController.isCalActive()) {
            btnPrev.setVisibility(step == STEP_INTRO ? View.GONE : View.VISIBLE);
            btnNext.setVisibility(View.VISIBLE);
        }
    }

    private void renderIntro() {
        titleView.setText("激活向导");
        body.addView(TvUi.text(this, "欢迎使用 TVKit。", TvUi.FG, 20));
        body.addView(TvUi.space(this, 12));
        addInfo("设备：" + android.os.Build.MANUFACTURER + " " + android.os.Build.MODEL);
        addInfo("Android：" + android.os.Build.VERSION.RELEASE + "（API " + android.os.Build.VERSION.SDK_INT + "）");
        addInfo("内核：" + System.getProperty("os.version"));
        addInfo("架构：" + UiUtil.primaryAbi());
        body.addView(TvUi.space(this, 16));
        body.addView(TvUi.text(this, calAvailable && debugAvailable
                ? "接下来会依次设置：遥控器校准、网络、时间、设备名称、调试选项，最后进入桌面。"
                : "当前会跳过不可用的服务步骤（" + (!calAvailable ? "遥控器校准" : "") + (!calAvailable && !debugAvailable ? "、" : "") + (!debugAvailable ? "调试" : "") + "），其余步骤照常。", TvUi.MUTED, 14));
        body.addView(TvUi.space(this, 10));
        body.addView(TvUi.text(this, "即将进入遥控器校准…", TvUi.MUTED, 13));
        if (!introScheduled) {
            introScheduled = true;
            ui.postDelayed(() -> {
                if (!isFinishing() && step == STEP_INTRO) { step = nextStep(STEP_INTRO); render(); }
            }, 3000);
        }
    }

    private void addInfo(String s) {
        TextView t = TvUi.text(this, s, TvUi.FG, 15);
        t.setPadding(0, TvUi.dp(this, 4), 0, TvUi.dp(this, 4));
        body.addView(t);
    }

    private void renderFinish() {
        titleView.setText("完成");
        body.addView(TvUi.text(this, "一切就绪，点击“完成”进入桌面。", TvUi.FG, 18));
        body.addView(TvUi.text(this, "之后可以在桌面的“设置”和“工具箱”里调整网络、时间、按键校准、调试与 Root 等。", TvUi.MUTED, 14));
        LegalNotices.render(this, body);
    }

    private void finishProvision() {
        boolean ok = false;
        try {
            android.provider.Settings.Global.putInt(getContentResolver(), android.provider.Settings.Global.DEVICE_PROVISIONED, 1);
            android.provider.Settings.Secure.putInt(getContentResolver(), "user_setup_complete", 1);
            android.provider.Settings.Secure.putInt(getContentResolver(), "tv_user_setup_complete", 1);
            ok = true;
        } catch (Exception ignored) {}
        if (!ok) {
            try { RootClient.sh("settings put global device_provisioned 1; settings put secure user_setup_complete 1; settings put secure tv_user_setup_complete 1"); } catch (Exception ignored) {}
        }
        HomePrefs.setSetupDone(this, true);
        Intent i = new Intent(this, HomeActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TASK);
        startActivity(i);
        finish();
    }
}
