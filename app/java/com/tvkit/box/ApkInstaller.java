package com.tvkit.box;

import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/** Standard (non-root) APK install via the system package installer. */
public final class ApkInstaller {
    private ApkInstaller() {}

    /** Copies the uploaded APK into cache/install so the system installer can read it. */
    public static File stage(Context ctx, File src, String name) throws Exception {
        File dir = ApkProvider.dir(ctx);
        cleanup(dir);
        String safe = LanServer.sanitizeName(name);
        if (safe.isEmpty()) safe = "app.apk";
        if (!safe.toLowerCase(Locale.ROOT).endsWith(".apk")) safe = safe + ".apk";
        File dest = new File(dir, System.currentTimeMillis() + "-" + safe);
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
        return dest;
    }

    private static void cleanup(File dir) {
        try {
            File[] files = dir.listFiles();
            if (files == null) return;
            long now = System.currentTimeMillis();
            for (File f : files) {
                if (f.isFile() && now - f.lastModified() > 24L * 3600 * 1000) f.delete();
            }
        } catch (Exception ignored) {}
    }

    public static Intent buildIntent(File apk) {
        Uri uri = ApkProvider.uriFor(apk);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, ApkProvider.APK_MIME);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        i.setClipData(ClipData.newRawUri(apk.getName(), uri));
        return i;
    }

    public static boolean canLaunch(Context ctx, File apk) {
        try {
            if (buildIntent(apk).resolveActivity(ctx.getPackageManager()) != null) return true;
            if (Build.VERSION.SDK_INT < 24) return fileIntent(apk).resolveActivity(ctx.getPackageManager()) != null;
            return false;
        } catch (Exception e) {
            return false;
        }
    }

    private static Intent fileIntent(File apk) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(Uri.fromFile(apk), ApkProvider.APK_MIME);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return i;
    }

    /** Returns null when the system installer was launched, otherwise an error message. */
    public static String launch(Context ctx, File apk) {
        try {
            Intent i = buildIntent(apk);
            if (i.resolveActivity(ctx.getPackageManager()) == null) {
                if (Build.VERSION.SDK_INT < 24) {
                    Intent legacy = fileIntent(apk);
                    if (legacy.resolveActivity(ctx.getPackageManager()) != null) {
                        ctx.startActivity(legacy);
                        return null;
                    }
                }
                return "未找到系统安装器";
            }
            ctx.startActivity(i);
            return null;
        } catch (Exception e) {
            return "启动系统安装器失败：" + e.getMessage();
        }
    }

    public static boolean canRequestPackageInstalls(Context ctx) {
        if (Build.VERSION.SDK_INT < 26) return true;
        try {
            return ctx.getPackageManager().canRequestPackageInstalls();
        } catch (Exception e) {
            return false;
        }
    }

    public static boolean openUnknownSourcesSettings(Context ctx) {
        try {
            Intent i;
            if (Build.VERSION.SDK_INT >= 26) {
                i = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + ctx.getPackageName()));
            } else {
                i = new Intent(Settings.ACTION_SECURITY_SETTINGS);
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
            return true;
        } catch (Exception e) {
            return false;
        }
    }
}
