package com.tvkit.box.ui;

import android.app.Activity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public final class TvPage {
    public final LinearLayout root;
    public final TextView title;
    public final ScrollView scroll;
    public final LinearLayout body;

    public TvPage(Activity a, String titleText) {
        root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(TvUi.BG);
        root.setPadding(TvUi.dp(a, 32), TvUi.dp(a, 24), TvUi.dp(a, 32), TvUi.dp(a, 24));
        title = TvUi.text(a, titleText, TvUi.FG, 26);
        root.addView(title);
        root.addView(TvUi.space(a, 16));
        scroll = new ScrollView(a);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
    }
}
