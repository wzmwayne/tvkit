package com.tvkit.box.ui;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.StateListDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.Switch;
import android.widget.LinearLayout;
import android.widget.TextView;

public final class TvUi {
    public static final int BG = 0xFF0E0E0E;
    public static final int SURFACE = 0xFF181818;
    public static final int SUBTLE = 0xFF232323;
    public static final int CONTROL = 0xFF2B2B2B;
    public static final int BORDER = 0xFF2F2F2F;
    public static final int FG = 0xFFE6E6E6;
    public static final int MUTED = 0xFF8C8C8C;
    public static final int DANGER = 0xFFCF6B6B;
    public static final int WARNING = 0xFFC9A34A;
    public static final int SUCCESS = 0xFF6FBF8F;

    private TvUi() {}

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    public static StateListDrawable bg(int normal, int focused) {
        StateListDrawable d = new StateListDrawable();
        d.addState(new int[]{android.R.attr.state_focused}, new ColorDrawable(focused));
        d.addState(new int[]{}, new ColorDrawable(normal));
        return d;
    }

    public static ColorStateList fgColors(int normal, int focused) {
        return new ColorStateList(new int[][]{ {android.R.attr.state_focused}, {} }, new int[]{ focused, normal });
    }

    public static TextView text(Context c, CharSequence s, int color, float sp) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setTextColor(color);
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        v.setIncludeFontPadding(false);
        return v;
    }

    public static TextView control(Context c, CharSequence s) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        v.setFocusable(true);
        v.setClickable(true);
        v.setBackground(bg(CONTROL, FG));
        v.setTextColor(fgColors(FG, BG));
        v.setMinHeight(dp(c, 48));
        return v;
    }

    public static TextView solid(Context c, CharSequence s) {
        TextView v = new TextView(c);
        v.setText(s);
        v.setGravity(Gravity.CENTER_VERTICAL);
        v.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        v.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        v.setFocusable(true);
        v.setClickable(true);
        v.setBackground(bg(FG, MUTED));
        v.setTextColor(ColorStateList.valueOf(BG));
        v.setMinHeight(dp(c, 48));
        return v;
    }

    public static void tile(View v, Context c) {
        v.setBackground(bg(SURFACE, CONTROL));
        v.setFocusable(true);
        v.setClickable(true);
    }

    /** Tile variant whose focused state is a solid white block (matches the "设置" button). */
    public static void tileWhite(View v, Context c) {
        v.setBackground(bg(SURFACE, FG));
        v.setFocusable(true);
        v.setClickable(true);
    }

    /** Text colours for tiles using {@link #tileWhite}: light normally, dark while focused. */
    public static ColorStateList tileLabelColors() {
        return fgColors(FG, BG);
    }

    public static EditText input(Context c, String hint) {
        EditText e = new EditText(c);
        e.setHint(hint);
        e.setHintTextColor(MUTED);
        e.setTextColor(FG);
        e.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        e.setBackground(bg(SUBTLE, CONTROL));
        e.setPadding(dp(c, 12), dp(c, 10), dp(c, 12), dp(c, 10));
        e.setSingleLine(true);
        return e;
    }

    public static Switch toggle(Context c, CharSequence label, boolean checked) {
        Switch sw = new Switch(c);
        sw.setText(label);
        sw.setChecked(checked);
        sw.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        sw.setTextColor(fgColors(FG, BG));
        sw.setBackground(bg(CONTROL, FG));
        sw.setPadding(dp(c, 16), dp(c, 10), dp(c, 16), dp(c, 10));
        sw.setMinHeight(dp(c, 48));
        sw.setFocusable(true);
        sw.setTrackTintList(new ColorStateList(new int[][]{ {android.R.attr.state_checked}, {} }, new int[]{ FG, SUBTLE }));
        sw.setThumbTintList(new ColorStateList(new int[][]{ {android.R.attr.state_checked}, {} }, new int[]{ BG, MUTED }));
        return sw;
    }

    public static LinearLayout row(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.HORIZONTAL);
        l.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    public static LinearLayout col(Context c) {
        LinearLayout l = new LinearLayout(c);
        l.setOrientation(LinearLayout.VERTICAL);
        l.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return l;
    }

    public static View space(Context c, int h) {
        View v = new View(c);
        v.setLayoutParams(new LinearLayout.LayoutParams(1, dp(c, h)));
        return v;
    }
}
