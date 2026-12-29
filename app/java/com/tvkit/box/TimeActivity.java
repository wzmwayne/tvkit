package com.tvkit.box;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;

import com.tvkit.box.ui.TvPage;

public class TimeActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        TvPage p = new TvPage(this, "时间与时区");
        setContentView(p.root);
        new TimeScreen(this, p.body).render();
    }
}
