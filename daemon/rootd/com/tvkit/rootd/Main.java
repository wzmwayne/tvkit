package com.tvkit.rootd;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.content.pm.SigningInfo;
import android.net.LocalServerSocket;
import android.net.LocalSocket;
import android.os.Build;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public final class Main {
    private static final String PRIMARY_DATA_DIR = "/data/system/tvkit";
    private static final String FALLBACK_DATA_DIR = "/data/local/tmp/tvkit";
    private static final String TRUSTED_SHA256 = "84e5cdf0a60c916a69527856b3f363548627ea0cdaf98ebaabfed90df21e5074";
    private static final String LOG = "/data/local/tmp/tvkit-root.log";
    private static final String LOG_SHELL = "/data/local/tmp/tvrootd-shell.log";
    private static final String SOCKET = "tvrootd";
    private static final int MAX_OUT = 256 * 1024;
    private static final int MAX_FILE = 4 * 1024 * 1024;
    private static final Object LOG_LOCK = new Object();
    private static final int DEFAULT_EXEC_TIMEOUT = 60;

    private static int appUid = -1;
    private static int myUid = -1;
    private static String dataDir = PRIMARY_DATA_DIR;
    private static String policyPath = PRIMARY_DATA_DIR + "/root_policy.json";
    private static String logPath = LOG;
    private static String socketName = SOCKET;
    private static PackageManager sPm;
    private static final Set<Integer> allowed = new HashSet<>();
    private static final Set<Integer> denied = new HashSet<>();
    private static final Set<Integer> prompted = new HashSet<>();
    private static final Map<Integer, String> pkgCache = new HashMap<>();

    public static void main(String[] args) throws Exception {
        myUid = android.os.Process.myUid();
        if (myUid != 0) logPath = LOG_SHELL;
        for (int i = 0; i + 1 < args.length; i++) {
            if ("--socket".equals(args[i])) socketName = args[i + 1];
        }
        dataDir = chooseDataDir();
        policyPath = dataDir + "/root_policy.json";
        log("tvrootd start uid=" + myUid + " dataDir=" + dataDir);
        for (int i = 0; i < 20; i++) {
            appUid = resolveUid("com.tvkit.box");
            if (appUid > 0) break;
            try { Thread.sleep(1000); } catch (InterruptedException ignored) {}
        }
        log("appUid=" + appUid);
        loadPolicy();
        // root mode manages the primary keymap; shell mode leaves it to the app/keyd fallback
        if (PRIMARY_DATA_DIR.equals(dataDir)) {
            try {
                File cfg = new File(dataDir, "keymap.json");
                if (!cfg.exists()) {
                    byte[] d = readFileBytes("/system/etc/tvkit/keymap.default.json");
                    if (d != null) { writeAtomic(cfg, d, 0644); log("default keymap installed"); }
                }
            } catch (Exception e) {}
        }
        LocalServerSocket srv = new LocalServerSocket(socketName);
        while (true) {
            LocalSocket s = null;
            try {
                s = srv.accept();
                handle(s);
            } catch (Exception e) {
                log("handle: " + e);
            } finally {
                try { if (s != null) s.close(); } catch (Exception ignored) {}
            }
        }
    }

    private static void chmod(String path, String mode) {
        try { Runtime.getRuntime().exec(new String[]{"/system/bin/chmod", mode, path}).waitFor(); } catch (Exception ignored) {}
    }

    private static String chooseDataDir() {
        String[] candidates = {PRIMARY_DATA_DIR, FALLBACK_DATA_DIR};
        for (String d : candidates) {
            try {
                File dir = new File(d);
                if (!dir.exists()) dir.mkdirs();
                if (!dir.isDirectory()) continue;
                chmod(d, "0711");
                File probe = new File(dir, ".write-probe-" + android.os.Process.myPid());
                FileOutputStream fo = new FileOutputStream(probe);
                fo.write(1);
                fo.close();
                probe.delete();
                return d;
            } catch (Exception e) {
                log("dataDir not writable: " + d + " (" + e + ")");
            }
        }
        return FALLBACK_DATA_DIR;
    }

    private static String remapDataPath(String path, String dir) {
        if (path == null || dir == null) return null;
        if (path.equals(PRIMARY_DATA_DIR)) return dir;
        if (path.startsWith(PRIMARY_DATA_DIR + "/")) return dir + path.substring(PRIMARY_DATA_DIR.length());
        return null;
    }

    private static byte[] readWithFallback(String path) {
        String active = remapDataPath(path, dataDir);
        if (active != null && !active.equals(path)) {
            byte[] b = readFileBytes(active);
            if (b != null) return b;
        }
        byte[] b = readFileBytes(path);
        if (b != null) return b;
        String fb = remapDataPath(path, FALLBACK_DATA_DIR);
        if (fb != null && !fb.equals(path) && !fb.equals(active)) return readFileBytes(fb);
        return null;
    }

    private static boolean writeWithFallback(String path, byte[] data, int mode) {
        try { writeAtomic(new File(path), data, mode); return true; } catch (Exception ignored) {}
        String active = remapDataPath(path, dataDir);
        if (active != null && !active.equals(path)) {
            try { writeAtomic(new File(active), data, mode); return true; } catch (Exception ignored) {}
        }
        String fb = remapDataPath(path, FALLBACK_DATA_DIR);
        if (fb != null && !fb.equals(path) && !fb.equals(active)) {
            try { writeAtomic(new File(fb), data, mode); return true; } catch (Exception ignored) {}
        }
        return false;
    }

    private static PackageManager packageManager() throws Exception {
        if (sPm != null) return sPm;
        if (Looper.myLooper() == null) Looper.prepare();
        Class<?> at = Class.forName("android.app.ActivityThread");
        Object th = at.getMethod("systemMain").invoke(null);
        Context ctx = (Context) at.getMethod("getSystemContext").invoke(th);
        sPm = ctx.getPackageManager();
        return sPm;
    }

    private static boolean signatureMatches(String pkg) {
        try {
            PackageManager pm = packageManager();
            Signature[] sigs = null;
            if (Build.VERSION.SDK_INT >= 28) {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES);
                SigningInfo si = pi.signingInfo;
                if (si != null) sigs = si.hasMultipleSigners() ? si.getApkContentsSigners() : si.getSigningCertificateHistory();
            } else {
                PackageInfo pi = pm.getPackageInfo(pkg, PackageManager.GET_SIGNATURES);
                sigs = pi.signatures;
            }
            if (sigs == null || sigs.length != 1) return false;
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(sigs[0].toByteArray());
            StringBuilder sb = new StringBuilder();
            for (byte b : digest) sb.append(String.format("%02x", b));
            return TRUSTED_SHA256.equals(sb.toString());
        } catch (Throwable t) {
            log("signature check failed: " + t);
            return false;
        }
    }

    private static int resolveUid(String pkg) {
        try {
            String out = shOut("/system/bin/cmd", "package", "list", "packages", "-U", pkg);
            Matcher m = Pattern.compile("uid:(\\d+)").matcher(out);
            if (m.find()) return Integer.parseInt(m.group(1));
        } catch (Exception ignored) {}
        return -1;
    }

    private static String pkgForUid(int uid) {
        if (pkgCache.containsKey(uid)) return pkgCache.get(uid);
        String res = null;
        try {
            String out = shOut("/system/bin/cmd", "package", "list", "packages", "-U");
            for (String line : out.split("\n")) {
                if (line.contains("uid:" + uid)) {
                    int sp = line.indexOf(' ');
                    String p = line.startsWith("package:") ? line.substring(8, sp > 0 ? sp : line.length()) : line;
                    res = p; break;
                }
            }
        } catch (Exception ignored) {}
        if (res != null) pkgCache.put(uid, res);
        return res;
    }

    private static String shOut(String... argv) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(argv);
        pb.redirectErrorStream(true);
        Process p = pb.start();
        String out = readAll(p.getInputStream());
        p.waitFor();
        return out;
    }

    private static String readAll(InputStream in) throws Exception {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) {
            if (bos.size() + n > MAX_OUT) { bos.write(buf, 0, Math.max(0, MAX_OUT - bos.size())); break; }
            bos.write(buf, 0, n);
        }
        return new String(bos.toByteArray(), StandardCharsets.UTF_8);
    }

    private static void log(String s) {
        synchronized (LOG_LOCK) {
            try (FileOutputStream fo = new FileOutputStream(logPath, true)) {
                String line = String.valueOf(System.currentTimeMillis() / 1000) + " " + s + "\n";
                fo.write(line.getBytes(StandardCharsets.UTF_8));
            } catch (Exception ignored) {}
        }
    }

    private static void loadPolicy() {
        try {
            byte[] b = readWithFallback(policyPath);
            if (b == null) return;
            String s = new String(b, StandardCharsets.UTF_8);
            Matcher m = Pattern.compile("\"allowed\"\\s*:\\s*\\[([^\\]]*)\\]").matcher(s);
            if (m.find()) {
                for (String x : m.group(1).split(",")) {
                    try { allowed.add(Integer.parseInt(x.trim())); } catch (Exception ignored) {}
                }
            }
        } catch (Exception ignored) {}
    }

    private static void savePolicy() {
        try {
            StringBuilder sb = new StringBuilder("{\"allowed\":[");
            boolean first = true;
            for (int u : allowed) { if (!first) sb.append(','); sb.append(u); first = false; }
            sb.append("]}");
            writeWithFallback(policyPath, sb.toString().getBytes(StandardCharsets.UTF_8), 0600);
        } catch (Exception ignored) {}
    }

    private static byte[] readFileBytes(String path) {
        try (FileInputStream in = new FileInputStream(path)) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) { bos.write(buf, 0, n); if (bos.size() > MAX_FILE) break; }
            return bos.toByteArray();
        } catch (Exception e) { return null; }
    }

    private static void writeAtomic(File target, byte[] data, int mode) throws Exception {
        File dir = target.getParentFile();
        if (dir != null) dir.mkdirs();
        File tmp = new File(target.getAbsolutePath() + ".tmp");
        try (FileOutputStream fo = new FileOutputStream(tmp)) { fo.write(data); fo.flush(); }
        chmod(tmp.getAbsolutePath(), String.format("%04o", mode));
        if (!tmp.renameTo(target)) {
            try (FileOutputStream fo = new FileOutputStream(target)) { fo.write(data); }
            tmp.delete();
            chmod(target.getAbsolutePath(), String.format("%04o", mode));
        }
    }

    private static String b64(String s) {
        return android.util.Base64.encodeToString(s.getBytes(StandardCharsets.UTF_8), android.util.Base64.NO_WRAP);
    }
    private static String unb64(String s) {
        return new String(android.util.Base64.decode(s, android.util.Base64.NO_WRAP), StandardCharsets.UTF_8);
    }
    private static byte[] unb64b(String s) {
        return android.util.Base64.decode(s, android.util.Base64.NO_WRAP);
    }

    private static int peerUid(LocalSocket s) {
        try {
            java.lang.reflect.Method m = s.getClass().getMethod("getPeerCredentials");
            Object cred = m.invoke(s);
            java.lang.reflect.Method g = cred.getClass().getMethod("getUid");
            return (Integer) g.invoke(cred);
        } catch (Exception e) {
            return -2;
        }
    }

    private static void reply(OutputStream os, String line) throws Exception {
        os.write((line + "\n").getBytes(StandardCharsets.UTF_8));
        os.flush();
    }

    private static void handle(LocalSocket s) throws Exception {
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int c;
        while ((c = in.read()) > 0 && c != '\n' && bos.size() < 1024 * 1024) bos.write(c);
        String line = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        if (line.isEmpty()) return;
        String[] p = line.split(" ");
        int uid = peerUid(s);
        String cmd = p[0];
        if ("PING".equals(cmd)) { reply(out, "OK pong uid=" + myUid); return; }
        if ("WHOAMI".equals(cmd)) { reply(out, "OK " + myUid); return; }
        if (!isAllowed(uid)) {
            log("deny uid=" + uid + " cmd=" + cmd);
            if (!prompted.contains(uid) && uid >= 0) {
                prompted.add(uid);
                String pkg = pkgForUid(uid);
                try {
                    new ProcessBuilder("/system/bin/am", "start", "--user", "0", "-n",
                            "com.tvkit.box/.RootRequestActivity", "--ei", "uid", String.valueOf(uid),
                            "--es", "pkg", pkg == null ? "unknown" : pkg).redirectErrorStream(true).start();
                } catch (Exception ignored) {}
            }
            reply(out, "ERR denied");
            return;
        }
        if ("EXEC".equals(cmd)) {
            if (p.length < 3) { reply(out, "ERR args"); return; }
            String cwd = unb64(p[1]);
            List<String> argv = new ArrayList<>();
            for (int i = 2; i < p.length; i++) argv.add(unb64(p[i]));
            String payload = doExec(cwd, argv, DEFAULT_EXEC_TIMEOUT);
            reply(out, "OK " + b64(payload));
        } else if ("EXECTO".equals(cmd)) {
            if (p.length < 4) { reply(out, "ERR args"); return; }
            int seconds = DEFAULT_EXEC_TIMEOUT;
            try { seconds = Integer.parseInt(unb64(p[1])); } catch (Exception ignored) {}
            if (seconds < 1) seconds = 1;
            if (seconds > 3600) seconds = 3600;
            String cwd = unb64(p[2]);
            List<String> argv = new ArrayList<>();
            for (int i = 3; i < p.length; i++) argv.add(unb64(p[i]));
            log("exec timeout=" + seconds + " cmd=" + (argv.isEmpty() ? "" : argv.get(argv.size() - 1)));
            String payload = doExec(cwd, argv, seconds);
            reply(out, "OK " + b64(payload));
        } else if ("READ".equals(cmd)) {
            if (p.length < 2) { reply(out, "ERR args"); return; }
            String path = unb64(p[1]);
            byte[] b = readWithFallback(path);
            if (b == null) { reply(out, "ERR notfound"); return; }
            reply(out, "OK " + android.util.Base64.encodeToString(b, android.util.Base64.NO_WRAP));
        } else if ("WRITE".equals(cmd)) {
            if (p.length < 3) { reply(out, "ERR args"); return; }
            String path = unb64(p[1]);
            byte[] b = unb64b(p[2]);
            if (!writeWithFallback(path, b, 0600)) { reply(out, "ERR write"); return; }
            reply(out, "OK");
        } else if ("ACTION".equals(cmd)) {
            if (p.length < 2) { reply(out, "ERR args"); return; }
            String name = unb64(p[1]);
            log("action uid=" + uid + " " + name);
            String comp = actionComponent(name);
            if (comp == null) { reply(out, "ERR action"); return; }
            new ProcessBuilder("/system/bin/am", "start", "--user", "0", "-n", comp).redirectErrorStream(true).start();
            reply(out, "OK");
        } else if ("ALLOW".equals(cmd)) {
            if (p.length < 2) { reply(out, "ERR args"); return; }
            try { allowed.add(Integer.parseInt(p[1])); savePolicy(); log("allow uid=" + p[1]); } catch (Exception ignored) {}
            reply(out, "OK");
        } else if ("DENY".equals(cmd)) {
            if (p.length < 2) { reply(out, "ERR args"); return; }
            try { int u = Integer.parseInt(p[1]); denied.add(u); allowed.remove(u); savePolicy(); log("deny uid=" + u); } catch (Exception ignored) {}
            reply(out, "OK");
        } else {
            reply(out, "ERR unknown");
        }
    }

    private static boolean isAllowed(int uid) {
        if (uid < 0) return false;
        if (uid == 0) return true;
        if (denied.contains(uid)) return false;
        if (allowed.contains(uid)) return true;
        if (appUid <= 0) appUid = resolveUid("com.tvkit.box");
        String pkg = pkgForUid(uid);
        if ("com.tvkit.box".equals(pkg) && signatureMatches("com.tvkit.box")) {
            if (appUid != uid) { appUid = uid; log("appUid resolved lazily=" + uid); }
            return true;
        }
        if ("com.tvkit.box".equals(pkg)) log("com.tvkit.box rejected: signature mismatch (uid=" + uid + ")");
        return false;
    }

    private static String actionComponent(String name) {
        if ("home".equals(name)) return "com.tvkit.box/.HomeActivity";
        if ("open_settings".equals(name) || "settings".equals(name)) return "com.tvkit.box/.SettingsActivity";
        if ("open_toolbox".equals(name) || "toolbox".equals(name)) return "com.tvkit.box/.ToolboxActivity";
        if (name.startsWith("launch:")) return name.substring(7);
        return null;
    }

    private static String doExec(String cwd, List<String> argv, int timeoutSec) {
        try {
            ProcessBuilder pb = new ProcessBuilder(argv);
            if (cwd != null && !cwd.isEmpty()) pb.directory(new File(cwd));
            pb.redirectErrorStream(true);
            final Process p = pb.start();
            final ByteArrayOutputStream buf = new ByteArrayOutputStream();
            Thread reader = new Thread(() -> {
                byte[] b = new byte[4096];
                int n;
                try {
                    InputStream is = p.getInputStream();
                    while ((n = is.read(b)) > 0) {
                        synchronized (buf) {
                            if (buf.size() < MAX_OUT) buf.write(b, 0, Math.min(n, MAX_OUT - buf.size()));
                        }
                    }
                } catch (Exception ignored) {}
            }, "exec-reader");
            reader.setDaemon(true);
            reader.start();
            boolean finished = p.waitFor(timeoutSec, TimeUnit.SECONDS);
            if (!finished) { p.destroyForcibly(); }
            reader.join(2000);
            String out;
            synchronized (buf) { out = new String(buf.toByteArray(), StandardCharsets.UTF_8); }
            if (!finished) out += "\n(timeout)";
            int rc = finished ? p.exitValue() : 124;
            log("exec rc=" + rc + " timeout=" + timeoutSec + " argv0=" + (argv.isEmpty() ? "" : argv.get(0)));
            return "RC=" + rc + "\n" + out;
        } catch (Exception e) {
            return "RC=127\nerror: " + e + "\n";
        }
    }
}
