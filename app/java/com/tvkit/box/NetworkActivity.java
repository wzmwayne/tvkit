package com.tvkit.box;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;

import com.tvkit.box.ui.TvPage;

public class NetworkActivity extends Activity {
    private NetworkScreen screen;
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        TvPage p = new TvPage(this, "网络与 Wi-Fi");
        setContentView(p.root);
        screen = new NetworkScreen(this, p.body);
        screen.render();
    }
    @Override protected void onResume() { super.onResume(); if (screen != null) screen.refreshStatus(); }
}
