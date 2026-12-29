package com.tvkit.box;

import android.graphics.Bitmap;

import io.nayuki.qrcodegen.QrCode;

public final class QrBitmap {
    private QrBitmap() {}
    public static Bitmap encode(String text, int sizePx) {
        QrCode qr = QrCode.encodeText(text, QrCode.Ecc.MEDIUM);
        final int quiet = 4;
        int n = qr.size;
        int total = n + quiet * 2;
        int scale = Math.max(1, sizePx / total);
        int out = total * scale;
        int[] px = new int[out * out];
        for (int y = 0; y < out; y++) {
            for (int x = 0; x < out; x++) {
                int mx = x / scale - quiet;
                int my = y / scale - quiet;
                boolean dark = mx >= 0 && my >= 0 && mx < n && my < n && qr.getModule(mx, my);
                px[y * out + x] = dark ? 0xFF000000 : 0xFFFFFFFF;
            }
        }
        Bitmap bmp = Bitmap.createBitmap(out, out, Bitmap.Config.ARGB_8888);
        bmp.setPixels(px, 0, out, 0, 0, out, out);
        return bmp;
    }
}