# WebView 更新说明

## 现状

- 已移除：原包内置的 AOSP WebView `com.android.webview` 116.0.5845.195（`/system/product/app/webview/` 整目录、fs_config 与 file_contexts 条目均已删除）
- 当前唯一 WebView：`com.thorium.webview` **Thorium WebView 159.0.8154.74**（arm32，来自 https://github.com/gz83/thorium 的 `SystemWebView_arm32.apk`，`/system/product/app/ThoriumWebView/ThoriumWebView.apk`）
- 设备上只有 Thorium 一个提供者，系统与所有应用都被强制使用它

## 为什么需要覆盖层

系统原有的 `/system/product/overlay/treble-overlay-highpriomisc.apk`（`me.phh.treble.overlay.highpriomisc`）以 **priority=8998** 覆盖 `android:config_webview_packages`，其中只列出 Google/AOSP/Bromite WebView。优先级更低的覆盖层会被压住而不生效。

`tools/webview/` 提供本项目的覆盖层源码：

- `AndroidManifest.xml`：package `com.tvkit.thorium.overlay`，`targetPackage="android"`，`isStatic="true"`，**priority=9999**
- `res/xml/config_webview_packages.xml`：只注册 `com.thorium.webview` 及其签名证书（`<signature>`），不再列出 `com.android.webview`
- `build_webview_overlay.sh`：用 aapt2 + apksigner 重建覆盖层 APK

重建并集成：

```bash
bash tvkit/tools/webview/build_webview_overlay.sh
# 产物：tvkit/tools/webview/out/treble-overlay-tvkit-thorium.apk
# 镜像路径：/system/product/overlay/treble-overlay-tvkit-thorium.apk
```

把 `SystemWebView_arm32.apk` 放到 `/system/product/app/ThoriumWebView/ThoriumWebView.apk`（0644 root:root），并在 `system_fs_config` / `system_file_contexts` 增加对应目录与文件条目。

## 验证

```bash
adb shell dumpsys webviewupdate | head -22
# 期望：Current WebView package: (com.thorium.webview, 159.0.8154.74)
adb shell cmd webviewupdate set-webview-implementation com.thorium.webview
```

实测：WebView 测试页加载 HTML 并执行 JS，UA 显示 `Chrome/159.0.8154.74`，渲染与 JS 均正常。

## 备注

- `com.android.webview` 已从镜像删除；不再提供 AOSP 回退。Thorium 是唯一注册且唯一安装的 WebView 实现。
- 也测试过 Mulch WebView（`us.spotco.mulch_wv` 131）：其官方覆盖层 targetSdk 过低且优先级不足；用 priority=9999 重建覆盖层同样可注册。最终镜像采用用户提供的 Thorium arm32。
- Thorium WebView APK 是预编译二进制，不随源码仓库分发；许可信息见 `THIRD_PARTY_NOTICES.md`。
