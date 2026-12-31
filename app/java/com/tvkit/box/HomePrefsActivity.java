package com.tvkit.box;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.widget.Switch;

import com.tvkit.box.ui.TvPage;
import com.tvkit.box.ui.TvUi;

public class HomePrefsActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        TvPage p = new TvPage(this, "桌面");
        setContentView(p.root);

        p.body.addView(TvUi.text(this, "桌面时钟与日期显示偏好。", TvUi.MUTED, 14));
        p.body.addView(TvUi.space(this, 10));
        Switch sw24 = TvUi.toggle(this, "24 小时制", HomePrefs.is24Hour(this));
        sw24.setOnCheckedChangeListener((v, checked) -> HomePrefs.set24Hour(this, checked));
        p.body.addView(sw24);
        p.body.addView(TvUi.space(this, 6));
        Switch swDate = TvUi.toggle(this, "显示日期与星期", HomePrefs.showDate(this));
        swDate.setOnCheckedChangeListener((v, checked) -> HomePrefs.setShowDate(this, checked));
        p.body.addView(swDate);
        p.body.addView(TvUi.space(this, 6));
        Switch swHints = TvUi.toggle(this, "显示操作提示", HomePrefs.hintsEnabled(this));
        swHints.setOnCheckedChangeListener((v, checked) -> HomePrefs.setHintsEnabled(this, checked));
        p.body.addView(swHints);
        p.body.addView(TvUi.space(this, 10));
        p.body.addView(TvUi.text(this, "关闭“显示操作提示”后，桌面与列表底部的提示文字会隐藏。修改后返回桌面生效。", TvUi.MUTED, 13));
    }
}
