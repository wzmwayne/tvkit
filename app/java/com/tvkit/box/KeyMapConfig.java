package com.tvkit.box;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

public final class KeyMapConfig {
    public static final String DATA_DIR = "/data/system/tvkit";
    public static final String PATH = DATA_DIR + "/keymap.json";
    public static final String DEFAULT_PATH = "/system/etc/tvkit/keymap.default.json";

    public final JSONObject root;

    private KeyMapConfig(JSONObject root) { this.root = root; }

    public static JSONObject defaultRoot() {
        try {
            JSONObject o = new JSONObject();
            o.put("version", 1);
            o.put("passthrough", true);
            o.put("virtual", "tvkey");
            o.put("devices", new JSONArray());
            o.put("maps", new JSONArray());
            return o;
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    public static KeyMapConfig load() {
        try {
            String s = RootClient.read(PATH);
            if (s != null && s.trim().startsWith("{")) return new KeyMapConfig(new JSONObject(s));
        } catch (Exception ignored) {}
        try {
            byte[] b = new byte[(int) new File(DEFAULT_PATH).length()];
            try (FileInputStream in = new FileInputStream(DEFAULT_PATH)) { in.read(b); }
            return new KeyMapConfig(new JSONObject(new String(b, StandardCharsets.UTF_8)));
        } catch (Exception ignored) {}
        return new KeyMapConfig(defaultRoot());
    }

    public static String defaultJson() {
        try { return defaultRoot().toString(2); } catch (Exception e) { return defaultRoot().toString(); }
    }

    public String toJson() {
        try { return root.toString(2); } catch (Exception e) { return root.toString(); }
    }

    public void save() throws IOException {
        RootClient.write(PATH, toJson());
        try { KeydClient.reload(); } catch (IOException ignored) {}
    }

    public static class Cap {
        public String dev;
        public int code;
        public int value;
        public Cap(String dev, int code, int value) { this.dev = dev; this.code = code; this.value = value; }
    }

    public static Cap parseCapture(String line) {
        if (line == null || !line.startsWith("CAP ")) return null;
        try {
            String[] p = line.trim().split(" ");
            if (p.length < 4) return null;
            String dev = RootClient.unb64(p[1]);
            int code = Integer.decode(p[2]);
            int value = Integer.parseInt(p[3]);
            return new Cap(dev, code, value);
        } catch (Exception e) { return null; }
    }

    public void addMap(String dev, int linuxKey, String type, String name) {
        try {
            JSONArray maps = root.optJSONArray("maps");
            if (maps == null) { maps = new JSONArray(); root.put("maps", maps); }
            JSONArray out = new JSONArray();
            for (int i = 0; i < maps.length(); i++) {
                JSONObject m = maps.optJSONObject(i);
                if (m == null) continue;
                if (dev.equals(m.optString("device")) && m.optInt("linux_key", -1) == linuxKey) continue;
                out.put(m);
            }
            JSONObject m = new JSONObject();
            m.put("device", dev);
            m.put("linux_key", linuxKey);
            m.put("type", type);
            m.put("name", name);
            out.put(m);
            root.put("maps", out);
        } catch (Exception ignored) {}
    }
}