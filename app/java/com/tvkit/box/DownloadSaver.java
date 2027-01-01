package com.tvkit.box;

import android.content.Context;
import android.media.MediaScannerConnection;
import android.os.Build;
import android.os.Environment;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/** Saves an uploaded file into the shared Download collection; MediaStore on Android 10+, legacy path below. */
public final class DownloadSaver {
    private DownloadSaver() {}

    public static String save(Context ctx, File src, String name) throws Exception {
        if (Build.VERSION.SDK_INT >= 29) return DownloadSaverModern.save(ctx, src, name);
        return saveLegacy(ctx, src, name);
    }

    private static String saveLegacy(Context ctx, File src, String name) throws Exception {
        if (!Environment.MEDIA_MOUNTED.equals(Environment.getExternalStorageState())) throw new Exception("外部存储不可用");
        if (!UiUtil.hasLegacyStoragePermission(ctx)) throw new Exception("需要存储权限（请允许 TVKit 访问存储）");
        String base = LanServer.sanitizeName(name);
        if (base.isEmpty()) throw new Exception("文件名为空");
        File dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建 Download 目录");
        String unique = uniqueFile(dir, base);
        File dest = new File(dir, unique);
        InputStream in = new FileInputStream(src);
        OutputStream out = new FileOutputStream(dest);
        try {
            byte[] buf = new byte[64 * 1024];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.flush();
        } finally {
            try { in.close(); } catch (Exception ignored) {}
            try { out.close(); } catch (Exception ignored) {}
        }
        try { MediaScannerConnection.scanFile(ctx, new String[]{dest.getAbsolutePath()}, new String[]{guessMime(unique)}, null); } catch (Exception ignored) {}
        return "Download/" + unique;
    }

    private static String uniqueFile(File dir, String base) {
        String stem = base, ext = "";
        int dot = base.lastIndexOf('.');
        if (dot > 0) { stem = base.substring(0, dot); ext = base.substring(dot); }
        String candidate = base;
        for (int i = 1; i < 10000; i++) {
            if (!new File(dir, candidate).exists()) return candidate;
            candidate = stem + "_" + i + ext;
        }
        return stem + "_" + System.currentTimeMillis() + ext;
    }

    private static String guessMime(String name) {
        int dot = name.lastIndexOf('.');
        if (dot >= 0) {
            String m = MimeTypeMap.getSingleton()
                    .getMimeTypeFromExtension(name.substring(dot + 1).toLowerCase(Locale.ROOT));
            if (m != null) return m;
        }
        return "application/octet-stream";
    }
}
