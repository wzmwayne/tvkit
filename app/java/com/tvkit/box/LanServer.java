package com.tvkit.box;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.SocketException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Minimal LAN transfer server (port 8067): upload an APK to install, or any file to Download.
 *
 * Uploads are consumed as a stream: bytes go straight to a temp file while progress is reported,
 * so the phone can render a progress bar and the TV can show the same task. POST replies with JSON
 * when the caller sends "Accept: application/json" (the bundled page uses XMLHttpRequest and never
 * navigates away); HTML is returned for plain form posts as a fallback.
 */
public class LanServer {
    public interface Listener {
        void onEvent(String kind, String name, boolean success, String message);
        default void onTaskStart(String kind, String name, long total) {}
        default void onProgress(String kind, String name, long done, long total, long bps) {}
        default void onTaskPhase(String kind, String name, String phase) {}
    }

    private static final long MAX_UPLOAD = 1024L * 1024 * 1024; // 1 GiB
    private static final int SOCKET_TIMEOUT_MS = 30 * 60 * 1000;
    private static final int COPY_BUF = 64 * 1024;

    private final Context ctx;
    private final String hostIp;
    private final int port;
    private volatile Listener listener;
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private final List<Socket> clients = Collections.synchronizedList(new ArrayList<Socket>());
    private volatile String pageCache;

    // task snapshot, exposed via GET /status so a reloaded page can pick progress up again
    private volatile boolean taskActive;
    private volatile String taskKind = "", taskName = "", taskPhase = "";
    private volatile long taskDone, taskTotal, taskBps;

    private static LanServer shared;

    /**
     * Returns the process-wide server for this port, starting it on first use. Reusing one instance
     * avoids a second Activity (or a re-created page) failing with EADDRINUSE.
     */
    public static synchronized LanServer acquire(Context ctx, String hostIp, int port, Listener l) throws IOException {
        if (shared != null && shared.running && shared.port == port && hostIp.equals(shared.hostIp)) {
            shared.listener = l;
            return shared;
        }
        if (shared != null) { try { shared.stop(); } catch (Exception ignored) {} shared = null; }
        LanServer s = new LanServer(ctx.getApplicationContext(), hostIp, port, l);
        s.start();
        shared = s;
        return s;
    }

    public static synchronized void release(LanServer s) {
        if (shared != null && shared == s) {
            try { shared.stop(); } catch (Exception ignored) {}
            shared = null;
        } else if (s != null) {
            try { s.stop(); } catch (Exception ignored) {}
        }
    }

    public static synchronized boolean isRunning(int port) {
        return shared != null && shared.running && shared.port == port;
    }

    private LanServer(Context ctx, String hostIp, int port, Listener listener) {
        this.ctx = ctx;
        this.hostIp = hostIp;
        this.port = port;
        this.listener = listener;
    }

    public void start() throws IOException {
        if (running) return;
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        serverSocket.bind(new InetSocketAddress(hostIp, port));
        running = true;
        acceptThread = new Thread(() -> {
            while (running) {
                try {
                    final Socket s = serverSocket.accept();
                    clients.add(s);
                    Thread t = new Thread(() -> handle(s), "lan-client");
                    t.setDaemon(true);
                    t.start();
                } catch (SocketException se) {
                    break;
                } catch (IOException e) {
                    if (!running) break;
                }
            }
        }, "lan-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public void stop() {
        running = false;
        try { if (serverSocket != null) serverSocket.close(); } catch (IOException ignored) {}
        synchronized (clients) {
            for (Socket s : clients) { try { s.close(); } catch (IOException ignored) {} }
            clients.clear();
        }
        if (acceptThread != null) acceptThread.interrupt();
        serverSocket = null;
        taskActive = false;
    }

    private boolean isJson(Map<String, String> headers) {
        String accept = headers.get("accept");
        if (accept != null && accept.toLowerCase(Locale.ROOT).contains("application/json")) return true;
        String xrw = headers.get("x-requested-with");
        return xrw != null && xrw.toLowerCase(Locale.ROOT).contains("xmlhttprequest");
    }

    private void handle(Socket s) {
        OutputStream out = null;
        boolean responded = false;
        try {
            s.setSoTimeout(SOCKET_TIMEOUT_MS);
            BufferedInputStream in = new BufferedInputStream(s.getInputStream(), COPY_BUF);
            out = s.getOutputStream();
            String reqLine = readLine(in);
            if (reqLine == null) return;
            String[] rp = reqLine.split(" ");
            if (rp.length < 3) {
                sendHtml(out, 400, "请求格式错误", resultPage("请求错误", "", "无效的 HTTP 请求", false));
                responded = true;
                return;
            }
            String method = rp[0];
            String path = rp[1];
            int q = path.indexOf('?');
            if (q >= 0) path = path.substring(0, q);
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int idx = line.indexOf(':');
                if (idx > 0) headers.put(line.substring(0, idx).trim().toLowerCase(Locale.ROOT), line.substring(idx + 1).trim());
            }
            if ("GET".equalsIgnoreCase(method) && ("/".equals(path) || "/index.html".equals(path))) {
                sendHtml(out, 200, "TVKit 局域网传输", page());
                responded = true;
                return;
            }
            if ("GET".equalsIgnoreCase(method) && "/status".equals(path)) {
                sendJson(out, 200, statusJson());
                responded = true;
                return;
            }
            if ("GET".equalsIgnoreCase(method) && "/favicon.ico".equals(path)) {
                out.write("HTTP/1.1 204 No Content\r\nConnection: close\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                out.flush();
                responded = true;
                return;
            }
            if ("POST".equalsIgnoreCase(method) && ("/install".equals(path) || "/upload".equals(path))) {
                handleUpload(in, out, path, headers);
                responded = true;
                return;
            }
            sendHtml(out, 404, "未找到", resultPage("404", "", "页面不存在", false));
            responded = true;
        } catch (Throwable t) {
            if (!responded && out != null) {
                try { sendJson(out, 500, jsonError("服务器内部错误：" + t)); } catch (Throwable ignored) {}
            }
        } finally {
            try { s.close(); } catch (IOException ignored) {}
            clients.remove(s);
        }
    }

    private void handleUpload(InputStream in, OutputStream out, String path, Map<String, String> headers) throws IOException {
        final boolean json = isJson(headers);
        final String kind = "/install".equals(path) ? "app" : "file";
        String ct = headers.get("content-type");
        String cl = headers.get("content-length");
        if (ct == null || !ct.toLowerCase(Locale.ROOT).startsWith("multipart/form-data") || cl == null) {
            respond(out, json, 400, false, "请求错误", "", "需要 multipart/form-data 上传（请使用上传页面）");
            return;
        }
        String boundary = extractBoundary(ct);
        if (boundary == null) {
            respond(out, json, 400, false, "请求错误", "", "缺少 multipart boundary");
            return;
        }
        long contentLength;
        try { contentLength = Long.parseLong(cl.trim()); } catch (Exception e) { contentLength = -1; }
        if (contentLength <= 0 || contentLength > MAX_UPLOAD) {
            respond(out, json, 413, false, "上传失败", "", "文件为空或超过 1GB 限制");
            return;
        }
        if ("100-continue".equalsIgnoreCase(headers.get("expect"))) {
            out.write("HTTP/1.1 100 Continue\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
            out.flush();
        }

        ProgressReporter rep = new ProgressReporter(kind, contentLength);
        CountingStream cs = new CountingStream(in, contentLength, rep);
        File temp = null;
        String fileName = "";
        try {
            File[] fileHolder = new File[1];
            String[] nameHolder = new String[1];
            if (!readFilePart(cs, boundary, rep, fileHolder, nameHolder)) {
                rep.finish();
                respond(out, json, 400, false, "上传失败", "", "未找到上传的文件字段（可能中断）");
                finishTask(kind, "", false, "上传中断");
                return;
            }
            temp = fileHolder[0];
            fileName = nameHolder[0];
            cs.drainTail();
            rep.finish();

            if (temp == null || temp.length() <= 0) {
                respond(out, json, 400, false, "上传失败", fileName, "收到的文件为空");
                finishTask(kind, fileName, false, "文件为空");
                return;
            }

            if ("app".equals(kind)) {
                if (!fileName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                    respond(out, json, 400, false, "安装失败", fileName, "安装只支持 .apk 文件");
                    finishTask(kind, fileName, false, "不是 APK 文件");
                    return;
                }
                String err = validateApk(temp);
                if (err != null) {
                    respond(out, json, 400, false, "安装失败", fileName, err);
                    finishTask(kind, fileName, false, err);
                    return;
                }
                phase(kind, fileName, "安装中");
                PackageInfo uploaded = null;
                try { uploaded = ctx.getPackageManager().getPackageArchiveInfo(temp.getAbsolutePath(), 0); } catch (Exception ignored) {}
                String rootFailure = null;
                String res;
                try {
                    res = UiUtil.stripRc(RootClient.shTimeout(600, "pm install -r " + UiUtil.shq(temp.getAbsolutePath()))).trim();
                } catch (Exception e) {
                    res = "失败：" + e.getMessage();
                }
                boolean rootOk = (res.contains("Success") || res.toLowerCase(Locale.ROOT).contains("success"))
                        && verifyInstalled(uploaded);
                if (rootOk) {
                    String msg = "已安装 " + fileName;
                    if (msg.length() > 300) msg = msg.substring(0, 300) + "…";
                    respond(out, json, 200, true, "应用已安装", fileName, msg);
                    finishTask(kind, fileName, true, msg);
                    return;
                }
                rootFailure = res.isEmpty() ? "rootd 安装未成功" : res;
                if (rootFailure.length() > 200) rootFailure = rootFailure.substring(0, 200) + "…";
                phase(kind, fileName, "准备系统安装器");
                File staged;
                try {
                    staged = ApkInstaller.stage(ctx, temp, fileName);
                } catch (Exception e) {
                    String msg = "rootd 安装未成功，准备系统安装器也失败：" + e.getMessage();
                    respond(out, json, 500, false, "应用安装失败", fileName, UiUtil.abbreviate(msg, 300));
                    finishTask(kind, fileName, false, msg);
                    return;
                }
                if (!ApkInstaller.canLaunch(ctx, staged)) {
                    String msg = "未找到系统安装器，无法安装" + (rootFailure == null ? "" : "（rootd：" + rootFailure + "）");
                    respond(out, json, 500, false, "应用安装失败", fileName, UiUtil.abbreviate(msg, 300));
                    finishTask(kind, fileName, false, msg);
                    return;
                }
                boolean needPerm = !ApkInstaller.canRequestPackageInstalls(ctx);
                String msg = needPerm
                        ? "已交给系统安装器；如系统提示，请允许 TVKit 安装未知应用并确认"
                        : "已交给系统安装器，请在电视上确认安装";
                if (rootFailure != null) msg = "rootd 安装未成功（" + rootFailure + "）；" + msg;
                respond(out, json, 200, true, "已请求安装", fileName, UiUtil.abbreviate(msg, 300));
                finishTask(kind, fileName, true, msg);
                final File target = staged;
                new Handler(Looper.getMainLooper()).postDelayed(() -> {
                    String launchErr = ApkInstaller.launch(ctx, target);
                    if (launchErr != null) {
                        try { android.widget.Toast.makeText(ctx, launchErr, android.widget.Toast.LENGTH_LONG).show(); } catch (Exception ignored) {}
                    }
                }, 500);
            } else {
                phase(kind, fileName, "保存中");
                String saved = null;
                String rootSaveFailure = null;
                try { saved = saveToDownload(temp, fileName); } catch (Exception e) { saved = "失败：" + e.getMessage(); }
                if (saved != null && saved.startsWith("失败")) { rootSaveFailure = saved; saved = null; }
                if (saved == null) {
                    try {
                        saved = DownloadSaver.save(ctx, temp, fileName);
                    } catch (Exception e) {
                        saved = "失败：" + e.getMessage()
                                + (rootSaveFailure == null ? "" : "（rootd：" + rootSaveFailure + "）");
                    }
                }
                boolean ok = !saved.startsWith("失败");
                String msg = ok ? "已保存到 " + saved : saved;
                respond(out, json, ok ? 200 : 500, ok, ok ? "文件已保存" : "文件保存失败", fileName, msg);
                finishTask(kind, fileName, ok, msg);
            }
        } catch (IOException ioe) {
            rep.finish();
            finishTask(kind, fileName, false, "传输中断：" + ioe.getMessage());
            try { respond(out, json, 400, false, "上传中断", fileName, "连接中断或超时，请重试"); } catch (Throwable ignored) {}
        } finally {
            if (temp != null) { try { temp.delete(); } catch (Exception ignored) {} }
        }
    }

    private void phase(String kind, String name, String ph) {
        taskKind = kind; taskName = name; taskPhase = ph;
        if (listener != null) listener.onTaskPhase(kind, name, ph);
    }

    private void finishTask(String kind, String name, boolean ok, String msg) {
        taskActive = false;
        taskPhase = "";
        if (listener != null) listener.onEvent(kind, name, ok, msg);
    }

    private String statusJson() {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"active\":").append(taskActive);
        sb.append(",\"kind\":\"").append(jsonEsc(taskKind)).append('"');
        sb.append(",\"name\":\"").append(jsonEsc(taskName)).append('"');
        sb.append(",\"phase\":\"").append(jsonEsc(taskPhase)).append('"');
        sb.append(",\"done\":").append(taskDone);
        sb.append(",\"total\":").append(taskTotal);
        sb.append(",\"bps\":").append(taskBps);
        sb.append("}");
        return sb.toString();
    }

    private String validateApk(File f) {
        try {
            PackageManager pm = ctx.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(f.getAbsolutePath(), 0);
            if (pi == null || pi.packageName == null) return "不是有效的 APK 文件";
            return null;
        } catch (Exception e) {
            return "APK 校验失败：" + e.getMessage();
        }
    }

    private boolean verifyInstalled(PackageInfo uploaded) {
        if (uploaded == null || uploaded.packageName == null) return true;
        for (int i = 0; i < 4; i++) {
            try {
                PackageInfo installed = ctx.getPackageManager().getPackageInfo(uploaded.packageName, 0);
                if (installed != null && installed.versionCode >= uploaded.versionCode) return true;
            } catch (Exception ignored) {}
            try { Thread.sleep(200); } catch (InterruptedException ignored) { break; }
        }
        return false;
    }

    private String saveToDownload(File temp, String name) throws Exception {
        String base = sanitizeName(name);
        if (base.isEmpty()) return "失败：文件名为空";
        String stem = base, ext = "";
        int dot = base.lastIndexOf('.');
        if (dot > 0) { stem = base.substring(0, dot); ext = base.substring(dot); }
        String cmd = "D=/sdcard/Download; mkdir -p \"$D\" || exit 1; "
                + "n=" + UiUtil.shq(base) + "; dest=\"$D/$n\"; "
                + "if [ -e \"$dest\" ]; then i=1; while [ -e \"$D/\"$(printf '%s_%s%s' " + UiUtil.shq(stem) + " \"$i\" " + UiUtil.shq(ext) + ") ]; do i=$((i+1)); done; dest=\"$D/\"$(printf '%s_%s%s' " + UiUtil.shq(stem) + " \"$i\" " + UiUtil.shq(ext) + "); fi; "
                + "cp -f " + UiUtil.shq(temp.getAbsolutePath()) + " \"$dest\" && chmod 0664 \"$dest\" && echo \"SAVED:$dest\"";
        String out = UiUtil.stripRc(RootClient.shTimeout(300, cmd));
        for (String line : out.split("\n")) {
            line = line.trim();
            if (line.startsWith("SAVED:")) {
                String path = line.substring(6);
                try {
                    String ok = UiUtil.stripRc(RootClient.shTimeout(30, "[ -f " + UiUtil.shq(path) + " ] && echo OK")).trim();
                    if (ok.contains("OK")) return path;
                } catch (Exception ignored) {}
                return "失败：rootd 复制后回读文件失败";
            }
        }
        String t = out.trim();
        return "失败：" + (t.isEmpty() ? "rootd 复制失败" : UiUtil.abbreviate(t, 200));
    }

    static String sanitizeName(String name) {
        if (name == null) return "";
        String n = name.replace('\\', '/');
        int slash = n.lastIndexOf('/');
        if (slash >= 0) n = n.substring(slash + 1);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c < 32 || c == 127) continue;
            sb.append(c);
        }
        String r = sb.toString().trim();
        while (r.startsWith(".")) r = r.substring(1);
        if (r.length() > 100) r = r.substring(r.length() - 100);
        return r;
    }

    private void respond(OutputStream out, boolean json, int code, boolean ok, String title, String file, String msg) {
        if (json) {
            StringBuilder sb = new StringBuilder("{");
            sb.append("\"ok\":").append(ok);
            sb.append(",\"title\":\"").append(jsonEsc(title)).append('"');
            sb.append(",\"file\":\"").append(jsonEsc(file)).append('"');
            sb.append(",\"message\":\"").append(jsonEsc(msg)).append('"');
            sb.append("}");
            sendJson(out, code, sb.toString());
        } else {
            sendHtml(out, code, title, resultPage(title, file, msg, ok));
        }
    }

    private static String jsonError(String msg) {
        StringBuilder sb = new StringBuilder("{");
        sb.append("\"ok\":false,\"title\":\"错误\"");
        sb.append(",\"file\":\"\"");
        sb.append(",\"message\":\"").append(jsonEsc(msg)).append('"');
        sb.append("}");
        return sb.toString();
    }

    private static String jsonEsc(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                default:
                    if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
                    else sb.append(c);
            }
        }
        return sb.toString();
    }

    private boolean sendJson(OutputStream out, int code, String body) {
        try {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            String head = "HTTP/1.1 " + code + " " + statusText(code) + "\r\n"
                    + "Content-Type: application/json; charset=utf-8\r\n"
                    + "Content-Length: " + b.length + "\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.UTF_8));
            out.write(b);
            out.flush();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private boolean sendHtml(OutputStream out, int code, String title, String html) {
        try {
            byte[] b = html.getBytes(StandardCharsets.UTF_8);
            String head = "HTTP/1.1 " + code + " " + statusText(code) + "\r\n"
                    + "Content-Type: text/html; charset=utf-8\r\n"
                    + "Content-Length: " + b.length + "\r\n"
                    + "Cache-Control: no-store\r\n"
                    + "Connection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.UTF_8));
            out.write(b);
            out.flush();
            return true;
        } catch (IOException e) {
            return false;
        }
    }

    private static String statusText(int code) {
        switch (code) {
            case 200: return "OK";
            case 400: return "Bad Request";
            case 404: return "Not Found";
            case 413: return "Payload Too Large";
            case 500: return "Internal Server Error";
            default: return "OK";
        }
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }

    private String resultPage(String title, String file, String msg, boolean ok) {
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>" + esc(title) + "</title>"
                + "<style>body{margin:0;background:#0e0e0e;color:#e6e6e6;font-family:system-ui,sans-serif;padding:20px}"
                + "h1{font-size:20px}.card{background:#181818;padding:16px}"
                + ".ok{color:#6fbf8f}.err{color:#cf6b6b}.mono{font-family:monospace;word-break:break-all}"
                + "a{color:#e6e6e6}</style></head><body><h1>TVKit 局域网传输</h1><div class=\"card\">"
                + "<p class=\"" + (ok ? "ok" : "err") + "\">" + esc(title) + "</p>"
                + (file == null || file.isEmpty() ? "" : "<p class=\"mono\">" + esc(file) + "</p>")
                + "<p class=\"" + (ok ? "ok" : "err") + "\">" + esc(msg) + "</p>"
                + "<p><a href=\"/\">返回</a></p></div></body></html>";
    }

    private String page() {
        String cached = pageCache;
        if (cached != null) return cached;
        String html = null;
        try (InputStream in = ctx.getAssets().open("lan.html")) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) > 0) bos.write(b, 0, n);
            html = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        } catch (Exception ignored) {}
        if (html == null || html.isEmpty()) html = fallbackPage();
        pageCache = html;
        return html;
    }

    private String fallbackPage() {
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\">"
                + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">"
                + "<title>TVKit 局域网传输</title>"
                + "<style>body{margin:0;background:#0e0e0e;color:#e6e6e6;font-family:system-ui,sans-serif;padding:20px}"
                + ".card{background:#181818;padding:16px;margin:0 0 12px}button{width:100%;padding:14px;background:#2b2b2b;color:#e6e6e6;border:0}</style></head><body>"
                + "<h1>TVKit 局域网传输</h1>"
                + "<form action=\"/install\" method=\"post\" enctype=\"multipart/form-data\"><div class=\"card\">"
                + "<p>安装应用（APK）</p><input type=\"file\" name=\"file\" accept=\".apk\" required><button>上传并安装</button></div></form>"
                + "<form action=\"/upload\" method=\"post\" enctype=\"multipart/form-data\"><div class=\"card\">"
                + "<p>发送文件到 Download</p><input type=\"file\" name=\"file\" required><button>上传到设备</button></div></form>"
                + "</body></html>";
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        int c;
        boolean any = false;
        while ((c = in.read()) >= 0) {
            any = true;
            if (c == '\n') break;
            bos.write(c);
        }
        if (!any) return null;
        String s = new String(bos.toByteArray(), StandardCharsets.UTF_8);
        if (s.endsWith("\r")) s = s.substring(0, s.length() - 1);
        return s;
    }

    private static String extractBoundary(String ct) {
        String lower = ct.toLowerCase(Locale.ROOT);
        int i = lower.indexOf("boundary=");
        if (i < 0) return null;
        String b = ct.substring(i + 9).trim();
        int semi = b.indexOf(';');
        if (semi >= 0) b = b.substring(0, semi).trim();
        if (b.startsWith("\"") && b.endsWith("\"") && b.length() >= 2) b = b.substring(1, b.length() - 1);
        return b.isEmpty() ? null : b;
    }

    private static String extractFilename(String disposition) {
        int i = disposition.indexOf("filename=\"");
        if (i >= 0) {
            int start = i + 10;
            int end = disposition.indexOf('"', start);
            return end > start ? disposition.substring(start, end) : disposition.substring(start);
        }
        i = disposition.indexOf("filename=");
        if (i >= 0) {
            int start = i + 9;
            int end = disposition.indexOf(';', start);
            String v = end > start ? disposition.substring(start, end) : disposition.substring(start);
            return v.trim();
        }
        return null;
    }

    private boolean readFilePart(InputStream in, String boundary, ProgressReporter rep,
                                 File[] fileOut, String[] nameOut) throws IOException {
        String expect = "--" + boundary;
        String line = readLine(in);
        int guard = 0;
        while (line != null && !line.equals(expect) && !line.equals(expect + "--") && guard++ < 50) line = readLine(in);
        if (line == null || line.equals(expect + "--")) return false;
        String fileName = null;
        while (true) {
            String h = readLine(in);
            if (h == null) return false;
            if (h.isEmpty()) break;
            if (h.toLowerCase(Locale.ROOT).startsWith("content-disposition:")) fileName = extractFilename(h);
        }
        if (fileName == null) return false;
        String safe = sanitizeName(fileName);
        rep.setName(safe.isEmpty() ? "file" : safe);
        File tmp = File.createTempFile("tvkit-upload-", ".bin", ctx.getCacheDir());
        boolean found;
        FileOutputStream fos = new FileOutputStream(tmp);
        try {
            found = pumpToFile(in, fos, ("\r\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1));
        } finally {
            try { fos.close(); } catch (IOException ignored) {}
        }
        if (!found) { try { tmp.delete(); } catch (Exception ignored) {} return false; }
        fileOut[0] = tmp;
        nameOut[0] = safe;
        return true;
    }

    /** Copies in until delim is found; returns true when the delimiter was consumed. */
    private static boolean pumpToFile(InputStream in, OutputStream out, byte[] delim) throws IOException {
        int d = delim.length;
        byte[] buf = new byte[COPY_BUF];
        byte[] carry = new byte[Math.max(0, d - 1)];
        int carryLen = 0;
        byte[] work = new byte[COPY_BUF + d];
        while (true) {
            int n = in.read(buf);
            if (n < 0) return false;
            System.arraycopy(carry, 0, work, 0, carryLen);
            System.arraycopy(buf, 0, work, carryLen, n);
            int len = carryLen + n;
            int idx = indexOf(work, len, delim);
            if (idx >= 0) {
                out.write(work, 0, idx);
                out.flush();
                return true;
            }
            int keep = Math.min(len, Math.max(0, d - 1));
            int writeLen = len - keep;
            if (writeLen > 0) out.write(work, 0, writeLen);
            System.arraycopy(work, len - keep, carry, 0, keep);
            carryLen = keep;
        }
    }

    private static int indexOf(byte[] a, int len, byte[] pat) {
        int last = len - pat.length;
        outer:
        for (int i = 0; i <= last; i++) {
            if (a[i] != pat[0]) continue;
            for (int j = 1; j < pat.length; j++) {
                if (a[i + j] != pat[j]) continue outer;
            }
            return i;
        }
        return -1;
    }

    private final class ProgressReporter {
        final String kind;
        final long total;
        String name = "";
        long bytes;
        long lastMs;
        long lastBytes;
        long lastReportMs;
        boolean muted;

        ProgressReporter(String kind, long total) {
            this.kind = kind;
            this.total = total;
        }

        void setName(String n) {
            name = n;
            taskActive = true;
            taskKind = kind;
            taskName = n;
            taskDone = 0;
            taskTotal = total;
            taskBps = 0;
            if (listener != null) listener.onTaskStart(kind, n, total);
        }

        void tick(long count) {
            if (muted) return;
            bytes = count;
            long now = System.currentTimeMillis();
            if (lastMs == 0) { lastMs = now; lastBytes = count; }
            if (now - lastReportMs < 200) return;
            long dt = now - lastMs;
            long bps = dt > 0 ? Math.max(0, (count - lastBytes) * 1000 / dt) : 0;
            lastReportMs = now;
            lastMs = now;
            lastBytes = count;
            taskActive = true;
            taskKind = kind;
            taskName = name;
            taskDone = count;
            taskTotal = total;
            taskBps = bps;
            if (listener != null) listener.onProgress(kind, name, count, total, bps);
        }

        void finish() {
            if (muted) return;
            muted = true;
            taskDone = Math.max(bytes, 0);
            taskTotal = total;
            taskBps = 0;
            if (listener != null) listener.onProgress(kind, name, bytes, total, 0);
        }
    }

    private static final class CountingStream extends InputStream {
        private final InputStream in;
        private final ProgressReporter rep;
        private long left;
        private final long total;
        private boolean quiet;

        CountingStream(InputStream in, long limit, ProgressReporter rep) {
            this.in = in;
            this.left = limit;
            this.total = limit;
            this.rep = rep;
        }

        @Override public int read() throws IOException {
            if (left <= 0) return -1;
            int c = in.read();
            if (c >= 0) { left--; if (!quiet) rep.tick(total - left); }
            return c;
        }

        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int n = in.read(b, off, (int) Math.min((long) len, left));
            if (n > 0) { left -= n; if (!quiet) rep.tick(total - left); }
            return n;
        }

        long remaining() { return Math.max(0, left); }

        /** Reads the trailing boundary bytes without counting them as file progress. */
        void drainTail() {
            quiet = true;
            try {
                byte[] b = new byte[8192];
                long max = Math.min(remaining(), 4L * 1024 * 1024);
                while (max > 0) {
                    int n = read(b, 0, (int) Math.min((long) b.length, max));
                    if (n < 0) break;
                    max -= n;
                }
            } catch (IOException ignored) {}
        }
    }
}
