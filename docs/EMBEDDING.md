# 将 TVKit 嵌入其他 Android 镜像

本文说明如何把 TVKit（应用 + 受管 root + 按键代理 + keylayout/配置）集成到**其他** Android 镜像中。TVKit 当前构建与验证目标是 **Amlogic S905L3A / Android 14 GSI / armv7 用户态**；换到其它设备、ABI 或 Android 版本时，见文末兼容性说明。

## 1. 需要嵌入的文件

先在本仓库构建出：`tvkit/build/TVKit.apk`、`tvkit/build/native/tvkeyd`、`tvkit/build/native/tvsu`、`tvkit/build/tvkit-root.jar`。

| 目标镜像内路径 | 来源 | 权限/属主 | 说明 |
|---|---|---|---|
| `/system/priv-app/TVKit/TVKit.apk` | `build/TVKit.apk` | 0644 root:root | TVKit 应用。放 priv-app 才能获得声明中的特权权限 |
| `/system/bin/tvkeyd` | `build/native/tvkeyd` | 0755 root:shell/root | 按键代理（EVIOCGRAB + uinput 虚拟键盘 `tvkey`，vid/pid `0x1209/0x0002`） |
| `/system/bin/tvsu` | `build/native/tvsu` | 0755 root:shell/root | 受管 su 客户端（非 setuid，连接 abstract socket `tvrootd`） |
| `/system/bin/tvrootd` | `sysroot/system/bin/tvrootd` | 0755 root:shell/root | 启动脚本：`app_process` 运行 `tvkit-root.jar` 的 `com.tvkit.rootd.Main` |
| `/system/framework/tvkit-root.jar` | `build/tvkit-root.jar` | 0644 root:root | rootd 守护进程（由 `app_process` 加载） |
| `/system/etc/init/tvkit.rc` | `sysroot/system/etc/init/tvkit.rc` | 0644 root:root | init 服务定义（见下方 SELinux 注意点） |
| `/system/usr/keylayout/tvkey.kl` | `tools/gen_tvkey_kl.py` 生成 | 0644 root:root | 虚拟键盘 `tvkey` 的按键映射（必须无重复键码） |
| `/system/etc/tvkit/keymap.default.json` | `sysroot/system/etc/tvkit/keymap.default.json` | 0644 root:root | 默认空映射；运行时实际配置在 `/data/system/tvkit/keymap.json` |
| `/system/etc/permissions/privapp-permissions-tvkit.xml` | `sysroot/system/etc/permissions/privapp-permissions-tvkit.xml` | 0644 root:root | 特权权限白名单（Android 10+ 强制校验时需要） |

> 也可放到 `/product/priv-app`、`/system_ext/priv-app` 等，权限与 SELinux 标签按目标镜像对应分区调整；下文以 `/system` 为例。

## 2. 镜像文件系统配置（fs_config / file_contexts）

以 AOSP 构建或手工解包系统镜像为例，需要为新增文件添加权限与 SELinux 上下文（路径按你的镜像根目录写，GSI system-as-root 镜像常见前缀是 `system/system/...`）：

```text
# fs_config（路径 属主uid 属组gid 权限）
system/system/priv-app/TVKit 0 0 0755
system/system/priv-app/TVKit/TVKit.apk 0 0 0644
system/system/bin/tvkeyd 0 2000 0755
system/system/bin/tvsu 0 2000 0755
system/system/bin/tvrootd 0 2000 0755
system/system/framework/tvkit-root.jar 0 0 0644
system/system/etc/init/tvkit.rc 0 0 0644
system/system/etc/tvkit 0 0 0755
system/system/etc/tvkit/keymap.default.json 0 0 0644
system/system/etc/permissions/privapp-permissions-tvkit.xml 0 0 0644
system/system/usr/keylayout/tvkey.kl 0 0 0644
```

```text
# file_contexts（SELinux 标签；按目标分区类型可用 system_file / product_file 等）
/system/system/priv-app/TVKit u:object_r:system_file:s0
/system/system/priv-app/TVKit/TVKit\.apk u:object_r:system_file:s0
/system/system/bin/tvkeyd u:object_r:system_file:s0
/system/system/bin/tvsu u:object_r:system_file:s0
/system/system/bin/tvrootd u:object_r:system_file:s0
/system/system/framework/tvkit-root\.jar u:object_r:system_file:s0
/system/system/etc/init/tvkit\.rc u:object_r:system_file:s0
/system/system/etc/tvkit u:object_r:system_file:s0
/system/system/etc/tvkit/keymap\.default\.json u:object_r:system_file:s0
/system/system/etc/permissions/privapp-permissions-tvkit\.xml u:object_r:system_file:s0
/system/system/usr/keylayout/tvkey\.kl u:object_r:system_file:s0
```

若用 `make_ext4fs` 打包（本项目流程）：

```bash
LD_LIBRARY_PATH=<tools> make_ext4fs -J -L system -T -1 \
  -S <system_file_contexts> -C <system_fs_config> \
  -l <分区字节数> -a system system.NEW <system_root>
```

`-S` 与 `-C` 必须包含上面的新条目；否则权限可能不对，Android 14 下 priv-app 权限白名单也可能被跳过/拒绝。

## 3. init 服务与 SELinux 关键点

`sysroot/system/etc/init/tvkit.rc`：

```rc
on early-boot
    write /sys/fs/selinux/enforce 0

on boot
    setprop service.adb.tcp.port 5555
    setprop persist.adb.tcp.port 5555
    restart adbd

service tvkeyd /system/bin/tvkeyd
    class core
    user root
    group root system input
    seclabel u:r:su:s0

service tvrootd /system/bin/tvrootd
    class main
    user root
    group root system
    seclabel u:r:su:s0
```

- **`seclabel u:r:su:s0` 不能省**：我们的服务二进制在镜像里标签是 `system_file`，没有 `init → 域` 的 SELinux 转换；Android 14 即使 SELinux 为 permissive 也会拒绝启动并报 “File ... has incorrect label or no domain transition”。本项目使用 GSI 已有的 `su` 域（`user` 构建需要确保 `su` 域存在）。
- 若目标镜像为 **enforcing** 或没有 `su` 域：需要为目标 ROM 编写/集成对应 sepolicy（`tvkeyd`、`tvrootd` 的域、exec_type、file_contexts 标签、uinput/evdev/socket/exec app_process 等 allow 规则），然后去掉 `seclabel` 或改成新域。仅在可信设备上才建议像本项目一样保持 permissive。
- `on early-boot write /sys/fs/selinux/enforce 0`：可按需删除；`on boot` 里的 ADB 5555 属性也按需删除/改成 0，避免在不需要调试的发布镜像中开放网络 ADB。
- `tvkeyd` 需要访问 `/dev/input/*` 和 `/dev/uinput`（root uid + input 组），`tvrootd` 需要 `app_process` 执行权限及 socket/目录权限；enforcing 下需额外放行。

## 4. 按键映射（重要：不可有重复键码）

`tvkey.kl` 必须基于**目标镜像自己的 `Generic.kl`** 生成，不要直接套用别的设备的 kl：

```bash
python3 tvkit/tools/gen_tvkey_kl.py \
  <你的镜像>/system/usr/keylayout/Generic.kl \
  <你的镜像>/system/usr/keylayout/tvkey.kl
```

脚本会移除被覆盖键码的原有条目，再追加 TVKit 映射并校验重复：

- 111 → DEL、176 → SETTINGS、232/353 → DPAD_CENTER、402 → CHANNEL_UP、403 → CHANNEL_DOWN、523 → POUND
- 104/109 保留 Generic.kl 的 PAGE_UP/PAGE_DOWN

**原因（实测）**：如果 `tvkey.kl` 里同一 scan code 出现两次，`KeyLayoutMap` 会报 `Duplicate entry for key scan code ...` 并拒绝整个文件，系统回退到 `Generic.kl`；在 S905L3A 遥控器上会导致 OK（Linux 353）等按键无法映射。另外我们实测该 Android 14 GSI 不读取 `/data/system/devices/keylayout`，请放到 `/system/usr/keylayout/` 或 `/vendor/usr/keylayout/`（或 Magisk 模块 overlay）。

同样，虚拟键盘的设备名为 `tvkey`、vendor `0x1209`、product `0x0002`；也可以用 `Vendor_1209_Product_0002.kl` 命名。键码表在 `native/keyd/tvkeyd.c` 的 `KEY_TABLE` 中维护。

## 5. 权限与 su

- 应用 manifest 声明了 `WRITE_SECURE_SETTINGS`、`INSTALL_PACKAGES`、`DELETE_PACKAGES`、`REBOOT`、`INJECT_EVENTS`、`READ_LOGS` 等特权权限；`privapp-permissions-tvkit.xml` 中列出的是实际需要的项。目标镜像若设 `ro.control_privapp_permissions=enforce`，必须把此 XML 放在 `/system/etc/permissions/`（或合并进镜像原有 whitelist），否则会启动失败/权限被拒。
- 项目建议**用自带的 `tvsu` 替换系统原有 `su`**（统一走 `tvrootd` 白名单与审计），详见 [NOFLASH_INSTALL.md](NOFLASH_INSTALL.md) 的“关于 su”一节。替换前备份原 su 并确认 `tvsu id` 可用；镜像中不需要额外保留旧的 `/system/xbin/su`。
- rootd 策略文件为 `/data/system/tvkit/root_policy.json`（shell 运行模式回退 `/data/local/tmp/tvkit/root_policy.json`）；`tvrootd` 对 uid 0、包名 `com.tvkit.box` 且签名匹配 TVKit 证书的 UID（支持延迟解析）以及策略文件中允许的 UID 授权，其他 UID 需授权。`tvkeyd` 日志 `/data/local/tmp/tvkeyd.log`，rootd 日志 `/data/local/tmp/tvkit-root.log`（shell 模式 `/data/local/tmp/tvrootd-shell.log`）。

## 6. 桌面与激活向导（可选）

- `HomeActivity` 带 `HOME` intent-filter（priority 1000），并且只检查 `device_provisioned == 1 && user_setup_complete == 1` 才显示桌面，否则启动 `WizardActivity`。
- 若想让 TVKit 成为首启默认桌面/向导：移除或停用目标镜像自带的 SetupWizard / Provision / 默认 Launcher（例如 GSI 中的 `SetupWraithPrebuilt`、`TvProvision`、`TvSampleLeanbackLauncher`、`TVLauncher` 等，具体以目标镜像为准），确保 `ro.setupwizard.mode=DISABLED`（或对应属性），并在首次开机后/构建时设置默认 HOME：

```bash
adb shell cmd package set-home-activity --user 0 com.tvkit.box/.HomeActivity
```

- 若保留目标镜像原有 setup wizard，也可只保留 TVKit 应用；在完成系统激活后手动或通过 `cmd package set-home-activity` 设为默认桌面，TVKit 向导可通过“重新运行向导”进入。

## 7. WebView（可选）

本项目镜像把 Thorium WebView 159（arm32）作为系统应用加入 `/system/product/app/ThoriumWebView/ThoriumWebView.apk`，并用 `tools/webview/` 生成的 priority=9999 覆盖层 `/system/product/overlay/treble-overlay-tvkit-thorium.apk` 注册提供者（详见 [WEBVIEW.md](WEBVIEW.md)）。嵌入其他镜像时：

- 若目标镜像已有高优先级 WebView 覆盖层，新覆盖层 priority 必须高于它；
- 覆盖层的 `<signature>` 必须匹配你要放入的 WebView APK 签名；
- Thorium APK 不在本仓库/Release 内，需自行从上游获取；不更新 WebView 时删除这两项即可，TVKit 不依赖 WebView。

## 8. 分区大小与重打包

- 仅增删 `/system` 内文件时，保持原分区大小与分区表不变，只重建 system 分区镜像并打包即可。
- 若需要**扩大 system 分区**（例如加入 96MB 的 Thorium WebView），必须同步修改目标设备的 DTB/分区表与刷机包配置（`image.cfg`、`platform.conf` 等）中的分区大小/布局；仅替换 system 镜像文件而不改分区表会导致刷写/挂载失败。改分区表风险高，务必先备份并可恢复（Amlogic USB 烧录模式是兜底）。
- 本项目 `tools/flash_direct.sh` 演示了不打包/不解压直接用裸分区文件刷 `system`；完整镜像可用 `aml_image_v2_packer_new` 重新打包并用 `-c` 校验。

## 9. 不同目标镜像/Android 版本的兼容性

| 情况 | 需要做的调整 |
|---|---|
| 仍是 Android 14 armv7（如其他 S905L3A GSI/TV 固件） | 按本文步骤直接嵌入；注意重建 `tvkey.kl`、privapp 白名单、sepolicy/`su` 域与默认桌面/向导 |
| Android 14 arm64（无 32 位兼容） | `tvkeyd`/`tvsu` 需用 NDK 编译为 `arm64-v8a`；APK/rootd jar 无 ABI 限制但需 `app_process` 路径正确（64 位通常是 `/system/bin/app_process64` 或 `app_process` 包装）；验证 `/system/bin/linker64` 与 32/64 位运行环境 |
| 其他 Android 版本（13 及以下/15） | 重新编译 APK（minSdk 19/target 34，检查 API 行为）、native（NDK 对应 API）、验证 init 服务/sepolicy/privapp 规则；`config_webview_packages`/overlay 机制可能不同 |
| 其他 SoC/遥控器 | 遥控器键码不同：先用 `getevent`/`evtest` 确认按键 Linux 码，更新 `tvkeyd.c` 的 `KEY_TABLE`、`tvkey.kl` 与 App 的键表（`KeyCalibrationController` 的键列表）；重新校准 |
| 有 Magisk/其它 su 管理 | 不要让旧的 su 覆盖 `tvsu`/`tvrootd`；按 [NOFLASH_INSTALL.md](NOFLASH_INSTALL.md) 方案 C 做 systemless 时，`service.sh` 启动守护进程并提供 keylayout overlay |

## 10. 嵌入后验证清单

```bash
adb shell getprop init.svc.tvkeyd        # running
adb shell getprop init.svc.tvrootd       # running
adb shell dumpsys input | grep -A12 'Device .*: tvkey'
adb logcat -d | grep -i KeyLayoutMap     # 不应出现 tvkey.kl Duplicate/Error
adb shell /system/bin/tvsu id            # uid=0(root)
adb shell dumpsys package com.tvkit.box | grep -E 'granted=true|REBOOT|INSTALL_PACKAGES'
adb shell cmd package set-home-activity --user 0 com.tvkit.box/.HomeActivity
```

常见故障：

- 服务未启动：看 `dmesg | grep -i 'tvkeyd\|tvrootd'`，多为缺少 `seclabel`/su 域或权限不对。
- 按键无效（尤其 OK/设置）：检查 `tvkey.kl` 是否有重复 scan code、是否在 `/system/usr/keylayout`（或 vendor）且标签/权限正确，不要放 `/data/system/devices/keylayout`。
- 应用权限被拒：检查 `privapp-permissions-tvkit.xml` 位置与 `ro.control_privapp_permissions` 设置。
- rootd 拒绝请求：查看 `/data/local/tmp/tvkit-root.log` 的 `deny uid=...`，确认 `com.tvkit.box` 的 UID 解析与 `root_policy.json`。

参考文档：[NOFLASH_INSTALL.md](NOFLASH_INSTALL.md)、[PROTOCOL.md](PROTOCOL.md)、[WEBVIEW.md](WEBVIEW.md)。
