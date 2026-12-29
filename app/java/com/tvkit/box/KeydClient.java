package com.tvkit.box;

import android.net.LocalSocket;
import android.net.LocalSocketAddress;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

public final class KeydClient {
    private static final String SOCKET = "tvkeyd";

    private KeydClient() {}

    public static String raw(String cmd) throws IOException {
        LocalSocket s = new LocalSocket();
        try {
            s.connect(new LocalSocketAddress(SOCKET));
            OutputStream os = s.getOutputStream();
            os.write((cmd + "\n").getBytes(StandardCharsets.UTF_8));
            os.flush();
            BufferedReader r = new BufferedReader(new InputStreamReader(s.getInputStream(), StandardCharsets.UTF_8));
            String line = r.readLine();
            return line == null ? "" : line;
        } finally {
            try { s.close(); } catch (IOException ignored) {}
        }
    }

    public static boolean available() {
        try { return raw("STATUS").startsWith("OK"); } catch (Exception e) { return false; }
    }

    public static void reload() throws IOException {
        String r = raw("RELOAD");
        if (!r.startsWith("OK")) throw new IOException(r);
    }

    public static LocalSocket openCapture() throws IOException {
        LocalSocket s = new LocalSocket();
        s.connect(new LocalSocketAddress(SOCKET));
        OutputStream os = s.getOutputStream();
        os.write("CAPTURE\n".getBytes(StandardCharsets.UTF_8));
        os.flush();
        return s;
    }
}
