package com.tvkit.box;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;
import android.util.Base64;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class RootClient {
    private static final String SOCKET = "tvrootd";
    private static final Object LOCK = new Object();

    private RootClient() {}

    public static String b64(String s) {
        return Base64.encodeToString(s.getBytes(StandardCharsets.UTF_8), Base64.NO_WRAP);
    }

    public static String unb64(String s) {
        return new String(Base64.decode(s, Base64.NO_WRAP), StandardCharsets.UTF_8);
    }

    public static String raw(String line) throws IOException {
        synchronized (LOCK) {
            LocalSocket s = new LocalSocket();
            try {
                s.connect(new LocalSocketAddress(SOCKET));
                OutputStream os = s.getOutputStream();
                os.write((line + "\n").getBytes(StandardCharsets.UTF_8));
                os.flush();
                BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
                String resp = r.readLine();
                if (resp == null) throw new IOException("no response");
                return resp;
            } finally {
                try { s.close(); } catch (IOException ignored) {}
            }
        }
    }

    public static boolean available() {
        try { return raw("PING").startsWith("OK"); } catch (Exception e) { return false; }
    }

    /** UID of the running tvrootd (0 = root, 2000 = shell), or -1 when unavailable. */
    public static int uid() {
        try {
            String r = raw("WHOAMI");
            if (r != null && r.startsWith("OK ")) return Integer.parseInt(r.substring(3).trim());
        } catch (Exception ignored) {}
        return -1;
    }

    /** True only when tvrootd itself runs as real root. Shell-mode rootd is intentionally not root. */
    public static boolean isRoot() {
        return uid() == 0;
    }

    private static String decodeOk(String resp) throws IOException {
        if (resp.startsWith("OK ")) return unb64(resp.substring(3));
        if (resp.equals("OK")) return "";
        throw new IOException(resp);
    }

    public static String exec(String cwd, String... argv) throws IOException {
        StringBuilder sb = new StringBuilder("EXEC ");
        sb.append(b64(cwd));
        for (String a : argv) { sb.append(' ').append(b64(a)); }
        return decodeOk(raw(sb.toString()));
    }

    /** Same as exec(), but lets the daemon use a longer timeout (seconds) for slow commands. */
    public static String execTimeout(int seconds, String cwd, String... argv) throws IOException {
        StringBuilder sb = new StringBuilder("EXECTO ");
        sb.append(b64(String.valueOf(seconds))).append(' ').append(b64(cwd));
        for (String a : argv) { sb.append(' ').append(b64(a)); }
        return decodeOk(raw(sb.toString()));
    }

    public static String sh(String cmd) throws IOException {
        return exec("/", "/system/bin/sh", "-c", cmd);
    }

    public static String shTimeout(int seconds, String cmd) throws IOException {
        return execTimeout(seconds, "/", "/system/bin/sh", "-c", cmd);
    }

    public static String read(String path) throws IOException {
        return decodeOk(raw("READ " + b64(path)));
    }

    public static void write(String path, String content) throws IOException {
        String r = raw("WRITE " + b64(path) + " " + b64(content));
        if (!r.startsWith("OK")) throw new IOException(r);
    }

    public static void action(String name) throws IOException {
        String r = raw("ACTION " + b64(name));
        if (!r.startsWith("OK")) throw new IOException(r);
    }

    public static void allowUid(int uid) throws IOException { raw("ALLOW " + uid); }
    public static void denyUid(int uid) throws IOException { raw("DENY " + uid); }
}
