# 不刷机安装 TVKit 及工具

不刷固件镜像也可以安装 TVKit。核心是把 TVKit 的 APK、受管 root（tvrootd/tvsu）和按键代理（tvkeyd）放到设备上并运行起来；是否写入 `/system` 取决于设备能否 remount rw 以及是否使用 Magisk。

## 前提

- 已按 [README](../README.md) 构建出 `tvkit/build/TVKit.apk`、`tvkit/build/native/tvkeyd`、`tvkit/build/native/tvsu`、`tvkit/build/tvkit-root.jar`。
- 设备为 Android 14 armv7（本项目目标）且 ADB 可用。
- 需要 root：`adb root` 可用（userdebug/eng，本项目测试机 `ro.debuggable=1`），或已有 su/Magisk。

## 方案 A：adb 写入系统分区（推荐，最接近本机现状态，恢复出厂仍保留）

不是刷机，只是把文件直接放进现有 `/system`（需 `adb root` 且能 `mount -o remount,rw /`）：

```bash
bash tvkit/tools/install_noflash.sh --mode system
# 或指定设备：--serial 192.168.0.104:5555
```

脚本会：
1. `adb root` + `mount -o remount,rw /`；
2. 推送 `TVKit.apk` 到 `/system/priv-app/TVKit/`；
3. 推送 `tvkeyd`、`tvsu`、`tvrootd`、`tvkit-root.jar`、`tvkit.rc`、`keymap.default.json`、`privapp-permissions-tvkit.xml`、`tvkey.kl`；
4. 设置权限并 `restorecon`；
5. `cmd package set-home-activity --user 0 com.tvkit.box/.HomeActivity`，重启后由 init 自动启动服务。

注意：如果系统镜像只读、remount 失败（如 user 版 + 锁 bootloader 且无 Magisk），请改用方案 B/C。

## 方案 B：纯 data/local 安装（不改 /system；需要 root 保持进程）

适合无法 remount /system、但能通过 `adb root`、su 或 Magisk 以 root 运行进程的设备：

```bash
bash tvkit/tools/install_noflash.sh --mode data
```

脚本会：
- 普通安装 APK（`adb install -r`，位于 `/data/app`）；
- 把 `tvkeyd`、`tvsu`、`tvkit-root.jar`、默认 keymap、`tvkey.kl` 放到 `/data/local/tmp/tvkit/`；
- 以 root 启动 `tvkeyd` 和 `app_process ... com.tvkit.rootd.Main`；
- 设置默认桌面并启动 TVKit。

限制与注意事项：
- 普通应用无法获得 priv-app 权限，但 TVKit 的受管操作（校准写入、网络、安装应用、日志、终端、应用管理等）都通过 rootd 执行；已在测试机上验证过 adb 安装 + 手动启动 rootd/keyd 的可用性。
- 特殊按键（OK=353、设置=176 等）需要 `/system/usr/keylayout/tvkey.kl` 才能被 Android 正确识别；方案 B 只把该文件放在 /data。可用 Magisk 模块把它挂到 `/system/usr/keylayout/`（见方案 C），否则部分按键可能回退为 Generic.kl 行为。
- `tvkeyd`/`tvrootd` 以 nohup 启动，重启后不会自动运行，需要 root 启动脚本（Magisk service.d）或重新执行。
- 恢复出厂设置会清除 `/data`（应用与脚本），需要重新安装；方案 A 写入 `/system`，不受恢复出厂影响。

## 方案 C：Magisk / KernelSU 模块（无系统修改且开机自启）

适合已 root（Magisk）但不想改 `/system` 的设备：

1. 建模块目录 `/data/adb/modules/tvkit/`，写 `module.prop`（id=tvkit、name=TVKit 等）。
2. 把 `tvkey.kl` 放到 `/data/adb/modules/tvkit/system/usr/keylayout/tvkey.kl`（Magisk 会覆盖挂载到 `/system/usr/keylayout/`，InputReader 能读到）。
3. 把二进制/jar 放到 `/data/local/tmp/tvkit/`（或模块的 system/bin、system/framework 目录，再用补丁脚本给 755/644 权限）。
4. 放 `/data/adb/modules/tvkit/service.sh`（或 `/data/adb/service.d/tvkit.sh`，755）：

```sh
#!/system/bin/sh
nohup /data/local/tmp/tvkit/tvkeyd >/dev/null 2>&1 &
nohup env CLASSPATH=/data/local/tmp/tvkit/tvkit-root.jar /system/bin/app_process /system/bin com.tvkit.rootd.Main >/dev/null 2>&1 &
```

5. 普通安装 APK 并设置默认桌面：

```bash
adb install -r tvkit/build/TVKit.apk
adb shell cmd package set-home-activity --user 0 com.tvkit.box/.HomeActivity
```

说明：Magisk 后挂载的 `/system/etc/init/tvkit.rc` 可能不会被 init 解析，因此不依赖该 rc，改为 service.sh 启动守护进程；如希望 init 服务也生效，则需把文件真正放到可写 `/system`（方案 A）。

## 方案 D：只装 APK（无 root / 不启动服务）

```bash
adb install -r tvkit/build/TVKit.apk
```

桌面会出现 TVKit 图标，可直接启动；普通模式不会进入激活向导。应用浏览/置顶/应用信息/卸载、系统信息、局域网文件传输、通过系统安装器安装 APK 均可用；网络/时间/设备名会自动尝试 rootd，失败后回退系统设置或本地保存；rootd 专属操作会先尝试，失败后回退到系统界面或明确报错。

## 方案 E：以 shell 身份运行 `tvrootd`（无 root 退路，官方支持）

没有 root 但有 adb shell 或可执行 shell 脚本的设备，可以先以 shell 身份启动 `tvrootd`，获得比普通应用更强但仍受 shell 权限限制的能力（静默安装/卸载、强停/清数据、设置、Wi-Fi 命令、日志、输入注入等）：

```bash
adb push tvkit/build/tvkit-root.jar /data/local/tmp/tvkit-root.jar
adb shell 'nohup env CLASSPATH=/data/local/tmp/tvkit-root.jar /system/bin/app_process /system/bin com.tvkit.rootd.Main >/dev/null 2>&1 &'
```

- 以 shell 身份运行时会自动探测数据目录：优先 `/data/system/tvkit`，不可写时回退 `/data/local/tmp/tvkit`；keymap 写入会回退到该目录，`tvkeyd` 会优先加载较新的 `/data/system/tvkit/keymap.json` 或 `/data/local/tmp/tvkit/keymap.json`。
- 日志使用 `/data/local/tmp/tvrootd-shell.log`；root 模式仍使用 `/data/local/tmp/tvkit-root.log`。
- 默认授权仍只针对包名 `com.tvkit.box` 且签名匹配 TVKit 证书的 UID；其他 UID 需要授权。
- 限制：shell 无法修改 `/data/system`（由 rootd 自动回退）、无法 `setenforce`、挂载系统分区或修改受保护属性；部分 SELinux enforcing 设备可能限制应用连接 shell 创建的 socket，需要 permissive 或对应 sepolicy。
- 可通过 `--socket <name>` 指定抽象 socket 名（默认 `tvrootd`），便于在不干扰已有 rootd 的情况下测试。

## 关于 su（建议：用 tvsu 替代原有 su）

TVKit 自带受管 root：`tvrootd`（root 守护进程）+ `tvsu`（非 setuid 客户端）。`tvsu` 通过 abstract socket `tvrootd` 请求执行，授权按 UID/包名白名单控制，并写入 `tvkit-root.log` 审计；支持 `tvsu <command...>`、`tvsu -c "cmd"` 以及兼容旧写法的 `tvsu 0 cmd`（等价于 `su -c` / `su 0` 的常见用法）。

**建议用我们的 `tvsu` 替换系统原有的 `su`**（例如 PHH su、Magisk 内置 su 或其它第三方 su），让所有请求统一经由 TVKit 的受管 rootd 授权与审计，而不是保留绕过管理的开放 su。参考步骤（先确认 `tvrootd` 已正常运行并可授权，否则替换后会失去常规 su 入口）：

```bash
adb root
adb shell 'mount -o remount,rw /'
# 备份原 su（可选，作为救援；确认路径以设备实际为准）
adb shell 'cp /system/xbin/su /system/xbin/su.orig 2>/dev/null || cp /system/bin/su /system/bin/su.orig 2>/dev/null || true'
# 用 tvsu 替换（两个路径存在哪个就替换哪个；也可二者都放同一份 tvsu）
adb push tvkit/build/native/tvsu /system/xbin/su
adb shell 'chmod 755 /system/xbin/su'
adb push tvkit/build/native/tvsu /system/bin/su
adb shell 'chmod 755 /system/bin/su'
adb shell 'restorecon /system/xbin/su /system/bin/su 2>/dev/null || true'
```

说明：
- 本项目镜像/方案 A 已不安装旧的 `/system/xbin/su`，而是保留 `/system/bin/tvsu`；把 `tvsu` 放到 `su` 路径只是为了兼容那些只会调用 `su` 的应用/脚本。
- 替换前务必备份原 su 并确保 `tvrootd` 可以正常响应 `tvsu id`；替换后普通 shell 调用 `su` 将按 rootd 白名单决定是否授权（`com.tvkit.box` 且签名匹配的 UID 与 uid 0 默认允许，其他 UID 可能触发 `RootRequestActivity` 询问）。
- 如果不确定是否需要，可先保留原 su，仅使用 `tvsu`；但不要保留一个绕过 TVKit 授权与审计的旧 su 给不受信任应用使用。

## 安装后检查

```bash
adb shell getprop init.svc.tvrootd   # 方案 A 期望 running
adb shell getprop init.svc.tvkeyd    # 方案 A 期望 running
adb shell ps -A | grep -E 'tvkeyd|rootd'
adb shell cmd package set-home-activity --user 0 com.tvkit.box/.HomeActivity
adb shell am start -n com.tvkit.box/.HomeActivity
```
