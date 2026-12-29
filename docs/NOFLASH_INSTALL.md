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

可以打开桌面/设置等界面，但按键校准、网络/时间写入、应用管理、局域网安装、终端、日志等依赖 `tvrootd`/`tvkeyd` 的功能会提示服务不可用。不是完整安装。

## 安装后检查

```bash
adb shell getprop init.svc.tvrootd   # 方案 A 期望 running
adb shell getprop init.svc.tvkeyd    # 方案 A 期望 running
adb shell ps -A | grep -E 'tvkeyd|rootd'
adb shell cmd package set-home-activity --user 0 com.tvkit.box/.HomeActivity
adb shell am start -n com.tvkit.box/.HomeActivity
```
