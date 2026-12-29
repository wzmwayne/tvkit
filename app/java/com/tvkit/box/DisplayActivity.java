package com.tvkit.box;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.os.Bundle;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.TextView;

public class DisplayActivity extends Activity {
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);
        PatternView pv = new PatternView(this);
        root.addView(pv, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        TextView hint = new TextView(this);
        hint.setText("画面边界测试 · 按返回键退出 · 按 OK 打开原生显示设置");
        hint.setTextColor(0xCCE6E6E6);
        hint.setTextSize(14);
        hint.setPadding(24, 16, 24, 16);
        hint.setBackgroundColor(0x66000000);
        FrameLayout.LayoutParams hlp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        hlp.setMargins(0, 0, 0, 20);
        root.addView(hint, hlp);
        setContentView(root);
    }

    @Override public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_CENTER || keyCode == KeyEvent.KEYCODE_ENTER) {
            UiUtil.openDisplaySettings(this);
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }

    static class PatternView extends View {
        private final Paint paint = new Paint();
        PatternView(Context c) { super(c); }
        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            canvas.drawColor(Color.BLACK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(2f);
            paint.setColor(0xFF3A3A3A);
            for (int i = 1; i < 16; i++) {
                float x = w * i / 16f, y = h * i / 16f;
                canvas.drawLine(x, 0, x, h, paint);
                canvas.drawLine(0, y, w, y, paint);
            }
            paint.setColor(Color.WHITE);
            paint.setStrokeWidth(8f);
            int inset = 6;
            canvas.drawRect(inset, inset, w - inset, h - inset, paint);
            int inner = Math.min(w, h) / 12;
            canvas.drawRect(inner, inner, w - inner, h - inner, paint);
            paint.setStrokeWidth(6f);
            canvas.drawLine(w / 2f - 80, h / 2f, w / 2f + 80, h / 2f, paint);
            canvas.drawLine(w / 2f, h / 2f - 80, w / 2f, h / 2f + 80, paint);
            paint.setStyle(Paint.Style.FILL);
            int s = 48;
            paint.setColor(Color.RED); canvas.drawRect(inset, inset, inset + s, inset + s, paint);
            paint.setColor(Color.GREEN); canvas.drawRect(w - inset - s, inset, w - inset, inset + s, paint);
            paint.setColor(Color.BLUE); canvas.drawRect(inset, h - inset - s, inset + s, h - inset, paint);
            paint.setColor(Color.YELLOW); canvas.drawRect(w - inset - s, h - inset - s, w - inset, h - inset, paint);
            paint.setColor(Color.WHITE);
            paint.setTextSize(36f);
            paint.setTextAlign(Paint.Align.CENTER);
            canvas.drawText("TVKit Display Test", w / 2f, h / 2f - 110, paint);
        }
    }
}
