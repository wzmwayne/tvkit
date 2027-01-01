package com.tvkit.box;

import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;
import android.webkit.MimeTypeMap;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Locale;

/** Android 10+ Download collection implementation, loaded only on API 29+. */
final class DownloadSaverModern {
    private DownloadSaverModern() {}

    static String save(Context ctx, File src, String name) throws Exception {
        String base = LanServer.sanitizeName(name);
        if (base.isEmpty()) throw new Exception("文件名为空");
        String unique = uniqueName(ctx, base);
        ContentResolver cr = ctx.getContentResolver();
        ContentValues v = new ContentValues();
        v.put(MediaStore.MediaColumns.DISPLAY_NAME, unique);
        v.put(MediaStore.MediaColumns.MIME_TYPE, guessMime(unique));
        v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/");
        v.put(MediaStore.MediaColumns.IS_PENDING, 1);
        Uri uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
        if (uri == null) throw new Exception("无法创建下载记录");
        OutputStream out = null;
        try {
            out = cr.openOutputStream(uri, "w");
            if (out == null) throw new Exception("无法写入下载文件");
            InputStream in = new FileInputStream(src);
            try {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.flush();
            } finally {
                try { in.close(); } catch (Exception ignored) {}
            }
            ContentValues done = new ContentValues();
            done.put(MediaStore.MediaColumns.IS_PENDING, 0);
            cr.update(uri, done, null, null);
            return "Download/" + unique;
        } catch (Exception e) {
            try { cr.delete(uri, null, null); } catch (Exception ignored) {}
            throw e;
        } finally {
            try { if (out != null) out.close(); } catch (Exception ignored) {}
        }
    }

    private static String uniqueName(Context ctx, String base) {
        String stem = base, ext = "";
        int dot = base.lastIndexOf('.');
        if (dot > 0) { stem = base.substring(0, dot); ext = base.substring(dot); }
        ContentResolver cr = ctx.getContentResolver();
        String candidate = base;
        for (int i = 1; i < 10000; i++) {
            if (!exists(cr, candidate)) return candidate;
            candidate = stem + "_" + i + ext;
        }
        return stem + "_" + System.currentTimeMillis() + ext;
    }

    private static boolean exists(ContentResolver cr, String name) {
        Cursor c = null;
        try {
            c = cr.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.MediaColumns.DISPLAY_NAME},
                    MediaStore.MediaColumns.DISPLAY_NAME + "=? AND "
                            + MediaStore.MediaColumns.RELATIVE_PATH + " LIKE ?",
                    new String[]{name, Environment.DIRECTORY_DOWNLOADS + "/%"}, null);
            return c != null && c.moveToFirst();
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) try { c.close(); } catch (Exception ignored) {}
        }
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
