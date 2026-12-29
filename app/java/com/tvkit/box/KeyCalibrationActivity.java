package com.tvkit.box;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.view.KeyEvent;

import com.tvkit.box.ui.TvPage;

public class KeyCalibrationActivity extends Activity {
    private KeyCalibrationController controller;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        TvPage p = new TvPage(this, "遥控器与按键");
        setContentView(p.root);
        boolean auto = getIntent() != null && getIntent().getBooleanExtra("autostart", false);
        controller = new KeyCalibrationController(this, p.body, auto, true, null);
        controller.render();
    }
    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (controller != null && controller.handleKeyDown(keyCode, event)) return true;
        return super.onKeyDown(keyCode, event);
    }
    @Override public boolean onKeyLongPress(int keyCode, KeyEvent event) {
        if (controller != null && controller.handleKeyLongPress(keyCode, event)) return true;
        return super.onKeyLongPress(keyCode, event);
    }
    @Override public boolean onKeyUp(int keyCode, KeyEvent event) {
        if (controller != null && controller.handleKeyUp(keyCode, event)) return true;
        return super.onKeyUp(keyCode, event);
    }
    @Override public void onBackPressed() {
        if (controller != null && controller.isCalActive()) { controller.cancel(); return; }
        super.onBackPressed();
    }
    @Override protected void onDestroy() {
        super.onDestroy();
        if (controller != null) controller.destroy();
    }
}
