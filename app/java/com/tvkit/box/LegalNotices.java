package com.tvkit.box;

import android.app.Activity;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.tvkit.box.ui.TvUi;

public final class LegalNotices {
    private LegalNotices() {}

    public static void render(Activity a, LinearLayout body) {
        body.addView(TvUi.space(a, 14));
        body.addView(TvUi.text(a, "开源许可与声明", TvUi.FG, 18));
        body.addView(TvUi.space(a, 8));

        addNote(a, body, "软件许可",
                "TVKit 源代码以 MIT 许可证发布。版权所有 (c) 2026 TVKit contributors。\n"
                + "Permission is hereby granted, free of charge, to any person obtaining a copy of this software and associated documentation files (the \"Software\"), to deal in the Software without restriction, including without limitation the rights to use, copy, modify, merge, publish, distribute, sublicense, and/or sell copies of the Software, and to permit persons to whom the Software is furnished to do so, subject to the following conditions:\n"
                + "The above copyright notice and this permission notice shall be included in all copies or substantial portions of the Software.\n"
                + "THE SOFTWARE IS PROVIDED \"AS IS\", WITHOUT WARRANTY OF ANY KIND, EXPRESS OR IMPLIED, INCLUDING BUT NOT LIMITED TO THE WARRANTIES OF MERCHANTABILITY, FITNESS FOR A PARTICULAR PURPOSE AND NONINFRINGEMENT. IN NO EVENT SHALL THE AUTHORS OR COPYRIGHT HOLDERS BE LIABLE FOR ANY CLAIM, DAMAGES OR OTHER LIABILITY, WHETHER IN AN ACTION OF CONTRACT, TORT OR OTHERWISE, ARISING FROM, OUT OF OR IN CONNECTION WITH THE SOFTWARE OR THE USE OR OTHER DEALINGS IN THE SOFTWARE.");

        addNote(a, body, "第三方组件",
                "• QR Code generator library（Project Nayuki，MIT License）——用于生成局域网访问二维码。\n"
                + "• Thorium WebView 159.0.8154.74（com.thorium.webview，BSD-3-Clause；Chromium 及其第三方组件保留各自许可；来源 https://github.com/gz83/thorium/releases）。\n"
                + "• 原系统保留的 AOSP WebView 116 及其他系统组件遵循各自许可。");

        addNote(a, body, "系统与商标声明",
                "系统底包、设备固件、Android/GSI 以及 Google/Amlogic 相关组件不属于 TVKit 项目，版权归各自权利人所有。"
                + "TVKit 与 Google、Amlogic 及其关联公司无任何隶属或背书关系。");

        addNote(a, body, "安全说明",
                "受管 root（tvrootd）默认将 SELinux 设为 Permissive，并可能开启 ADB 网络调试（5555）；"
                + "局域网配置页（8067 端口）无登录鉴权，仅应在可信局域网使用，离开该页面会自动关闭服务器。"
                + "可在“设置”或“工具箱 → 调试与 Root”中关闭相关开关。");

        body.addView(TvUi.space(a, 6));
        body.addView(TvUi.text(a, "完整许可与说明见项目 LICENSE、THIRD_PARTY_NOTICES.md 与 docs/。", TvUi.MUTED, 12));
    }

    private static void addNote(Activity a, LinearLayout body, String heading, String text) {
        body.addView(TvUi.text(a, heading, TvUi.MUTED, 13));
        body.addView(TvUi.space(a, 3));
        TextView t = TvUi.text(a, text, TvUi.FG, 12);
        t.setLineSpacing(TvUi.dp(a, 2), 1f);
        t.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        body.addView(t);
        body.addView(TvUi.space(a, 8));
    }
}
