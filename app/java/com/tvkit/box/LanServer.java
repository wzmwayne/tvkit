package com.tvkit.box;

import android.content.Context;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;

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

public class LanServer {
    public interface Listener {
        void onEvent(String kind, String name, boolean success, String message);
    }

    private final Context ctx;
    private final String hostIp;
    private final int port;
    private final Listener listener;
    private volatile boolean running;
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private final List<Socket> clients = Collections.synchronizedList(new ArrayList<>());

    public LanServer(Context ctx, String hostIp, int port, Listener listener) {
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
    }

    private void report(String kind, String name, boolean ok, String msg) {
        if (listener != null) listener.onEvent(kind, name, ok, msg);
    }

    private void handle(Socket s) {
        try {
            s.setSoTimeout(15000);
            BufferedInputStream in = new BufferedInputStream(s.getInputStream());
            OutputStream out = s.getOutputStream();
            String reqLine = readLine(in);
            if (reqLine == null) return;
            String[] rp = reqLine.split(" ");
            if (rp.length < 3) { sendHtml(out, 400, "请求格式错误", resultPage("请求错误", "", "无效的 HTTP 请求", false)); return; }
            String method = rp[0];
            String path = rp[1].split("\\?")[0];
            Map<String, String> headers = new HashMap<>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int idx = line.indexOf(':');
                if (idx > 0) headers.put(line.substring(0, idx).trim().toLowerCase(Locale.ROOT), line.substring(idx + 1).trim());
            }
            if ("GET".equalsIgnoreCase(method) && ("/".equals(path) || "/index.html".equals(path))) {
                sendHtml(out, 200, "TVKit 局域网传输", indexPage());
                return;
            }
            if ("POST".equalsIgnoreCase(method) && ("/install".equals(path) || "/upload".equals(path))) {
                String ct = headers.get("content-type");
                String cl = headers.get("content-length");
                if (ct == null || !ct.toLowerCase(Locale.ROOT).startsWith("multipart/form-data") || cl == null) {
                    sendHtml(out, 400, "请求错误", resultPage("请求错误", "", "需要 multipart/form-data 上传", false));
                    return;
                }
                String boundary = extractBoundary(ct);
                if (boundary == null) {
                    sendHtml(out, 400, "请求错误", resultPage("请求错误", "", "缺少 multipart boundary", false));
                    return;
                }
                long contentLength;
                try { contentLength = Long.parseLong(cl); } catch (Exception e) { contentLength = -1; }
                if (contentLength <= 0 || contentLength > 600L * 1024 * 1024) {
                    sendHtml(out, 413, "文件过大", resultPage("上传失败", "", "文件为空或超过 512MB 限制", false));
                    return;
                }
                File temp = null;
                String fileName = null;
                try {
                    Upload up = readMultipart(new BoundedInputStream(in, contentLength), boundary);
                    if (up == null || up.file == null || up.fileName == null || up.fileName.trim().isEmpty()) {
                        sendHtml(out, 400, "上传失败", resultPage("上传失败", "", "未找到上传的文件字段", false));
                        return;
                    }
                    temp = up.file;
                    fileName = up.fileName;
                    if ("/install".equals(path)) {
                        if (!fileName.toLowerCase(Locale.ROOT).endsWith(".apk")) {
                            sendHtml(out, 400, "上传失败", resultPage("安装失败", fileName, "安装只支持 .apk 文件", false));
                            report("app", fileName, false, "不是 APK 文件");
                            return;
                        }
                        String err = validateApk(temp);
                        if (err != null) {
                            sendHtml(out, 400, "安装失败", resultPage("安装失败", fileName, err, false));
                            report("app", fileName, false, err);
                            return;
                        }
                        String res;
                        try { res = UiUtil.stripRc(RootClient.sh("pm install -r " + UiUtil.shq(temp.getAbsolutePath()))).trim(); }
                        catch (Exception e) { res = "失败：" + e.getMessage(); }
                        boolean ok = res.contains("Success") || res.toLowerCase(Locale.ROOT).contains("success");
                        String msg = ok ? "已安装" : (res.isEmpty() ? "安装失败（无输出）" : res);
                        if (msg.length() > 300) msg = msg.substring(0, 300) + "…";
                        sendHtml(out, ok ? 200 : 500, ok ? "安装成功" : "安装失败", resultPage(ok ? "应用已安装" : "应用安装失败", fileName, msg, ok));
                        report("app", fileName, ok, msg);
                    } else {
                        String saved;
                        try { saved = saveToDownload(temp, fileName); } catch (Exception e) { saved = "失败：" + e.getMessage(); }
                        boolean ok = !saved.startsWith("失败");
                        String msg = ok ? "已保存到 " + saved : saved;
                        sendHtml(out, ok ? 200 : 500, ok ? "上传成功" : "上传失败", resultPage(ok ? "文件已保存" : "文件保存失败", fileName, msg, ok));
                        report("file", fileName, ok, msg);
                    }
                } finally {
                    if (temp != null) { try { temp.delete(); } catch (Exception ignored) {} }
                }
                return;
            }
            sendHtml(out, 404, "未找到", resultPage("404", "", "页面不存在", false));
        } catch (Exception ignored) {
        } finally {
            try { s.close(); } catch (IOException ignored) {}
            clients.remove(s);
        }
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
        String out = UiUtil.stripRc(RootClient.sh(cmd));
        for (String line : out.split("\n")) {
            line = line.trim();
            if (line.startsWith("SAVED:")) return line.substring(6);
        }
        String t = out.trim();
        return "失败：" + (t.isEmpty() ? "rootd 复制失败" : UiUtil.abbreviate(t, 200));
    }

    private static String sanitizeName(String name) {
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

    private String css() {
        return "<style>"
                + "*{box-sizing:border-box}body{margin:0;background:#0e0e0e;color:#e6e6e6;font-family:system-ui,-apple-system,'Segoe UI','Noto Sans SC',sans-serif;padding:20px}"
                + "h1{font-size:24px;font-weight:600;margin:0 0 16px}h2{font-size:16px;font-weight:500;margin:0 0 10px;color:#e6e6e6}"
                + ".hint{color:#8c8c8c;font-size:13px;margin:0 0 16px}"
                + ".card{background:#181818;padding:16px;margin:0 0 12px}"
                + "input[type=file]{display:block;width:100%;background:#232323;color:#e6e6e6;padding:12px;margin:0 0 12px;border:0;font-size:15px}"
                + "button{display:block;width:100%;background:#2b2b2b;color:#e6e6e6;border:0;padding:14px 16px;font-size:16px;text-align:left}"
                + "button:hover,button:active{background:#e6e6e6;color:#0e0e0e}"
                + "a{color:#e6e6e6;text-decoration:none}a:hover{text-decoration:underline}"
                + ".back{display:inline-block;background:#2b2b2b;color:#e6e6e6;padding:12px 16px;margin-top:8px}"
                + ".ok{color:#6fbf8f}.err{color:#cf6b6b}.mono{font-family:ui-monospace,Menlo,Consolas,monospace;word-break:break-all}"
                + "</style>";
    }

    private String wrap(String title, String inner) {
        return "<!doctype html><html lang=\"zh-CN\"><head><meta charset=\"utf-8\"><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><title>" + esc(title) + "</title>" + css() + "</head><body>" + inner + "</body></html>";
    }

    private String indexPage() {
        return wrap("TVKit 局域网传输",
                "<h1>TVKit 局域网传输</h1>"
                + "<p class=\"hint\">与电视同一局域网时可用：上传 APK 直接安装，或上传文件保存到设备的 Download 目录。</p>"
                + "<form action=\"/install\" method=\"post\" enctype=\"multipart/form-data\">"
                + "<div class=\"card\"><h2>安装应用（APK）</h2><input type=\"file\" name=\"file\" accept=\".apk,application/vnd.android.package-archive\" required><button>上传并安装</button></div></form>"
                + "<form action=\"/upload\" method=\"post\" enctype=\"multipart/form-data\">"
                + "<div class=\"card\"><h2>发送文件到 Download</h2><input type=\"file\" name=\"file\" required><button>上传到设备</button></div></form>");
    }

    private String resultPage(String title, String file, String msg, boolean ok) {
        return wrap("TVKit 局域网传输 - " + title,
                "<h1>TVKit 局域网传输</h1><div class=\"card\">"
                + "<h2 class=\"" + (ok ? "ok" : "err") + "\">" + esc(title) + "</h2>"
                + (file == null || file.isEmpty() ? "" : "<p class=\"mono\">" + esc(file) + "</p>")
                + "<p class=\"" + (ok ? "ok" : "err") + "\">" + esc(msg) + "</p>"
                + "<a class=\"back\" href=\"/\">返回</a></div>");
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
        String[] keys = {"filename=\"", "filename="};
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

    private static class Upload { File file; String fileName; }

    private Upload readMultipart(InputStream in, String boundary) throws IOException {
        String first = readLine(in);
        String expect = "--" + boundary;
        int guard = 0;
        while (first != null && !first.equals(expect) && guard++ < 20) first = readLine(in);
        if (first == null) return null;
        String fileName = null;
        while (true) {
            String h = readLine(in);
            if (h == null || h.isEmpty()) break;
            if (h.toLowerCase(Locale.ROOT).startsWith("content-disposition:")) fileName = extractFilename(h);
        }
        if (fileName == null) return null;
        File tmp = File.createTempFile("tvkit-upload-", ".bin", ctx.getCacheDir());
        boolean found;
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            found = copyUntilBoundary(in, fos, ("\r\n--" + boundary).getBytes(StandardCharsets.ISO_8859_1));
        }
        if (!found) { try { tmp.delete(); } catch (Exception ignored) {} return null; }
        // consume trailing "--" or CRLF of next part
        try { in.read(); in.read(); } catch (Exception ignored) {}
        Upload up = new Upload();
        up.file = tmp;
        String safe = sanitizeName(fileName);
        up.fileName = safe;
        return up;
    }

    private static boolean copyUntilBoundary(InputStream in, OutputStream out, byte[] delim) throws IOException {
        int d = delim.length;
        int[] win = new int[d];
        long total = 0;
        while (true) {
            int c = in.read();
            if (c < 0) return false;
            win[(int) (total % d)] = c;
            total++;
            if (total >= d) {
                int start = (int) (total % d);
                boolean match = true;
                for (int i = 0; i < d; i++) {
                    if (win[(start + i) % d] != (delim[i] & 0xFF)) { match = false; break; }
                }
                if (match) return true;
                out.write(win[start]);
            }
        }
    }

    private static class BoundedInputStream extends InputStream {
        private final InputStream in;
        private long left;
        BoundedInputStream(InputStream in, long limit) { this.in = in; this.left = limit; }
        @Override public int read() throws IOException {
            if (left <= 0) return -1;
            int c = in.read();
            if (c >= 0) left--;
            return c;
        }
        @Override public int read(byte[] b, int off, int len) throws IOException {
            if (left <= 0) return -1;
            int n = in.read(b, off, (int) Math.min(len, left));
            if (n > 0) left -= n;
            return n;
        }
        @Override public int available() throws IOException { return (int) Math.min(in.available(), left); }
    }
}
