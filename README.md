# TVKit

TVKit 是一套面向 Amlogic S905L3A（UNT403A，Android 14 GSI，armv7 用户态）的自制系统内置套件：原生 TV 桌面、激活向导、设置、工具箱（应用管理/终端/日志/局域网传输等）、受管 root 和系统级遥控器按键代理。

界面采用自研 `TvUi` 组件库：深色、扁平、无描边，焦点用反色/色块表示。

## 功能

- **桌面 / 启动入口**：`HomeActivity` 同时声明 `HOME`、`LAUNCHER`、`LEANBACK_LAUNCHER`，普通安装后桌面有 TVKit 图标；上 1/3 大号时间日期 + 右上角“设置”，下方显示已置顶应用；≤6 个为单行居中，>6 个分两行居中（奇数时第一行多一个）；长按 OK/菜单取消置顶；在最后一行按下进入“全部应用”，PgDn 为等效快捷键。
- **全部应用**：实时刷新（监听包变化广播）；不排除首页已显示的应用；隐藏系统应用；同时收录只有 `LEANBACK_LAUNCHER` 的电视应用；长按 OK/菜单打开应用操作菜单（置顶/取消置顶/应用信息/强行停止/清除数据/卸载）；底部“系统应用”进入独立的系统应用页。焦点为白色反色，置顶项有标记。
- **激活向导**：仅系统模式（rootd 以 root 运行）下首启自动进行；普通安装模式（无 root）始终不进入向导。系统模式下按可用服务跳过缺失的校准/调试步骤。
- **设置**：独立设置页：网络与 Wi-Fi、时间与时区、遥控器与按键（查看/重置映射）、设备名称、显示与画面（测试图）、桌面偏好（含“显示操作提示”开关）；系统分组含原生设置入口，系统模式额外显示重新运行向导/重置激活状态；底部工具箱入口。普通模式会自动回退系统设置页或本地保存。
- **工具箱**：系统信息（标准 API 始终可用，rootd 可用时追加运行信息）、应用管理（强停/停用/启用/清数据/卸载/应用信息，先尝试 rootd，失败回退系统应用信息/卸载界面）、调试与 Root、日志、终端、局域网配置、电源（均会先尝试 rootd，失败明确报错）。
- **局域网配置**：内置端口 8067 的局域网 HTTP 服务器；电视页显示二维码与访问地址；上传 APK 先尝试 rootd `pm install`，失败回退系统安装器；上传文件先尝试 rootd 保存，失败回退 MediaStore（Android 10+）或公开 Download 目录（旧系统）；离开页面自动关闭服务器。
- **受管 root**：`tvrootd`（app_process 守护进程，abstract socket `tvrootd`）；默认只对包名 `com.tvkit.box` 且签名匹配 TVKit 证书的 UID 自动授权，其他 UID 走允许/拒绝/询问；支持 root 与 shell 两种运行身份（shell 模式自动使用 `/data/local/tmp/tvkit` 数据目录与 keymap 回退路径）；另含 `tvsu` 非 setuid 客户端。
- **兼容性**：最低支持 Android 4.4（API 19），targetSdk 34。Android 10+ 使用 MediaStore Downloads；Android 7-9 使用公开 Download 目录（运行时存储权限）；Android 4.4-6 安装回退使用 file URI。
- **按键代理**：`tvkeyd`（EVIOCGRAB 抓取输入设备 + uinput 虚拟键盘 `tvkey`，配置文件 `/data/system/tvkit/keymap.json`，与 App 协作校准/热重载）。
- **WebView 更新**：镜像内置 Thorium WebView 159（arm32，系统应用），通过优先级 9999 的覆盖层注册提供者；**AOSP WebView 已从镜像移除，系统只保留 Thorium 一个 WebView 实现**。详见 [docs/WEBVIEW.md](docs/WEBVIEW.md)。
- **启动素材**：`tools/gen_boot_assets.py` 生成方型开机 Logo 和 1080p 启动动画。

## 目录

```
tvkit/
├── app/                         Android 应用源码（包名 com.tvkit.box）
│   ├── AndroidManifest.xml
│   ├── java/com/tvkit/box/      各 Activity、RootClient、KeydClient、KeyMapConfig、校准控制器等
│   ├── java/io/nayuki/qrcodegen/ 第三方二维码生成库（MIT，见 THIRD_PARTY_NOTICES.md）
│   └── res/                     主题与图标
├── daemon/rootd/                受管 root 守护进程 Java 源码（编译为 tvkit-root.jar）
├── native/keyd/tvkeyd.c         按键代理（C，NDK armv7）
├── native/su/tvsu.c             受管 su 客户端（C）
├── sysroot/                     打进 system 镜像的文件
│   └── system/{bin,etc,usr/...}
├── tools/install_noflash.sh     不刷机安装脚本（adb root：system/data 两种模式）
├── tools/gen_boot_assets.py     启动 Logo/动画生成脚本
├── tools/gen_tvkey_kl.py        从目标 Generic.kl 生成无重复键码的 tvkey.kl
├── tools/flash_direct.sh        不经打包/解包，直接用裸分区文件 USB 刷写（g12a）
├── tools/webview/               WebView 提供者覆盖层源码（priority 9999，注册 Thorium WebView）
├── docs/NOFLASH_INSTALL.md      不刷机安装 TVKit 及工具（adb/Magisk 方案）
├── docs/EMBEDDING.md            将 TVKit 应用与功能嵌入其他 Android 镜像
├── docs/FIRMWARE.md             整合固件镜像版本/校验值/外部下载说明（不随仓库分发）
├── build.sh                     构建 APK
├── build_native.sh              构建 tvkeyd/tvsu/tvkit-root.jar
├── README.md
├── LICENSE
└── THIRD_PARTY_NOTICES.md
```

## 构建

依赖（路径默认位于仓库上一级工作区，可按实际环境调整脚本路径）：

- JDK 17+（JDK 25 已验证）
- Android SDK：platform `android-34`，build-tools `34.0.0`（aapt2/zipalign/apksigner）与 `36.0.0` 的 `d8`
- Android NDK `29.0.14206865`（armv7a clang）
- 固件打包额外需要 Amlogic 的 `make_ext4fs`、`aml_image_v2_packer` 等工具（不在本仓库内分发）

### 用 make 构建（推荐）

```bash
cd tvkit
make              # = make all：native + apk
make apk          # 只构建 APK
make native       # 只构建 tvkeyd / tvsu / tvkit-root.jar
make check        # apksigner 校验已构建的 APK
make fingerprint  # 打印签名证书 SHA-256（确认是同一把钥匙）
make help         # 全部目标
```

口令不会被写进脚本或命令行，按以下优先级解析：

1. 环境变量 `TVKIT_KS_PASS`（`export TVKIT_KS_PASS=...`，命令前加空格可不进 shell 历史）
2. `make apk KS_PASS_FILE=~/.config/tvkit/ks.pass`（读取文件第一行）
3. `~/.config/tvkit/ks.pass`（`chmod 600`）
4. `pass show tvkit/keystore`（装了 password-store 时自动读取第一行）
5. 以上都没有：构建时交互提示一次（`read -s`，不回显）

其它目标：

| 目标 | 作用 |
|---|---|
| `make boot-assets` | 生成开机 logo 与启动动画（需 ImageMagick） |
| `make keylayout` | 由目标镜像的 `Generic.kl` 生成无重复键码的 `tvkey.kl` |
| `make webview-overlay` | 构建 WebView 提供者覆盖层 |
| `make sync-system` | 把产物同步进 `BUILD14` 系统树 |
| `make image-system` | 重新生成 `system.PARTITION` |
| `make image` | 同步 + 系统分区 + 打包完整镜像 |
| `make install` / `make install-data` | adb 安装到 `/system` 或 `/data` |
| `make flash-system` / `make flash-all` | USB 烧录模式直刷 |
| `make dist` | 生成源码压缩包 |
| `make env` | 打印当前路径与口令来源状态（不显示口令） |

可用变量覆盖路径：`SDK=`、`BUILD14=`、`MAKE_EXT4FS=`、`PACKER=`、`SYSTEM_SIZE=`、`IMAGE_NAME=`、`SERIAL=`、`GENERIC_KL=`。示例：

```bash
make image BUILD14=/data/build14 PACKER=/opt/aml/aml_image_v2_packer_new
make install SERIAL=192.168.0.108:5555
```

不使用 make 时仍可直接调用脚本：`bash build_native.sh`、`bash build.sh`。

产物：`tvkit/build/TVKit.apk`、`tvkit/build/native/tvkeyd`、`tvkit/build/native/tvsu`、`tvkit/build/tvkit-root.jar`。

> 签名密钥（`build/tvkit.keystore`，PKCS12）不要提交到仓库；`make clean` 不会删除它，`make distclean FORCE=1` 才会。

### 修改签名口令

```bash
bash tools/rekey_keystore.sh build/tvkit.keystore tvkit
```

交互输入旧口令与新口令；脚本会校验证书指纹不变、并用新口令签一个测试包，全部通过才替换文件，同时粉碎旧口令副本。

### 集成进 system 镜像

将以下文件放入 system 分区对应路径（并确保 fs_config/file_contexts 权限、SELinux 上下文正确）：

- `/system/priv-app/TVKit/TVKit.apk`
- `/system/bin/tvkeyd`、`/system/bin/tvsu`、`/system/bin/tvrootd`
- `/system/framework/tvkit-root.jar`
- `/system/etc/init/tvkit.rc`（需要在 service 上设置 `seclabel u:r:su:s0`，否则 init 在 SELinux 下拒绝启动）
- `/system/etc/tvkit/keymap.default.json`
- `/system/etc/permissions/privapp-permissions-tvkit.xml`
- `/system/usr/keylayout/tvkey.kl`

构建时还需要的 vendor/system 私有底包（Amlogic 原厂固件、Google GMS 等）不随本仓库分发，请自备合法来源。

### 直接刷写（g12a，免打包/解包）

`tvkit/tools/flash_direct.sh` 直接读取裸分区文件（`build14/level1/*.PARTITION`、`DDR.USB`、`_aml_dtb.PARTITION` 等），通过 Amlogic USB 烧录协议加载 DDR/u-boot 并写分区，不生成也不解压完整镜像：

```bash
./tvkit/tools/flash_direct.sh                # 只写 system（快速迭代）
./tvkit/tools/flash_direct.sh system logo    # 写指定分区
./tvkit/tools/flash_direct.sh --all          # 写全部裸分区（不擦除 data）
./tvkit/tools/flash_direct.sh --all --wipe   # 擦除分区表后写全部（会清空 data）
```

刷机工具/二进制（`update`、`aml_image_v2_packer` 等）需自备，不在本仓库内。

## 固件镜像下载（不随仓库分发）

本仓库不托管固件镜像；整合固件使用的底包来自网络流传、**无法溯源**（版权归原权利人，本项目不主张权利），仅建议用于自有设备学习/备份、非商用，详见 [docs/FIRMWARE.md](docs/FIRMWARE.md)。也可使用自己的底包按 [docs/NOFLASH_INSTALL.md](docs/NOFLASH_INSTALL.md) 或 [docs/EMBEDDING.md](docs/EMBEDDING.md) 自行安装/嵌入。

## 嵌入其他镜像

见 [docs/EMBEDDING.md](docs/EMBEDDING.md)：文件放置、fs_config/file_contexts、init/SELinux（`seclabel`）、按键布局生成、权限与 su、默认桌面/向导、WebView、分区大小与跨 ROM/ABI 兼容性。

## 不刷机安装

见 [docs/NOFLASH_INSTALL.md](docs/NOFLASH_INSTALL.md)：支持 `adb root` 写入 `/system`（推荐、恢复出厂仍保留）、纯 `/data` 运行（不改系统）、Magisk/KernelSU 模块等方案，也包含 `tvkit/tools/install_noflash.sh` 脚本用法。

## 普通 APK 安装（无 root）

```bash
adb install -r tvkit/build/TVKit.apk
```

- 桌面/应用列表出现 TVKit 图标，可直接启动；普通模式不会自动进入激活向导。
- 可用：应用浏览/置顶/应用信息/系统卸载、系统信息、网络/时间/设备名（自动回退系统设置或本地保存）、局域网传文件、通过系统安装器安装 APK。
- rootd 专属操作会先尝试执行；失败后回退到系统界面或明确报错。
- 若以 shell 身份运行 `tvrootd`（见 NOFLASH_INSTALL 方案 E），还可获得 shell 能做的静默安装/卸载、强停/清数据、设置、Wi-Fi、日志等能力。

## Root 与 su（建议）

TVKit 自带受管 root：`tvrootd` 守护进程 + `tvsu` 客户端（非 setuid，通过 abstract socket `tvrootd` 按白名单授权并审计）。默认授权收紧为“包名 `com.tvkit.box` 且签名匹配 TVKit 证书”，其他 UID 需授权；同时支持以 shell 身份运行 rootd 作为无 root 退路。**建议用本项目的 `tvsu` 替换系统原有的 `su`**：把 `tvsu` 放到原 `su` 路径（如 `/system/xbin/su` 或 `/system/bin/su`，`chmod 755`），并移除原 su（保留一份 `su.orig` 备份以便救援）。`tvsu` 兼容 `su -c "cmd"` 与 `su 0 cmd` 形式，这样依赖 `su` 的应用/脚本也会统一走 TVKit 的受管 root 与审计。详细步骤与风险提示见 [docs/NOFLASH_INSTALL.md](docs/NOFLASH_INSTALL.md)。

## GitHub CI 发布

- `.github/workflows/ci.yml`：push/PR 时构建 native 组件和无签名 APK。
- `.github/workflows/release.yml`：推送 `v*` 标签（或手动指定已有标签）后构建并签名 APK，上传 `/apk/TVKit-<versionName>-<versionCode>.apk` 到 SourceForge，并创建 GitHub Release（APK、tvkeyd、tvsu、tvkit-root.jar、SHA256SUMS.txt）。
- TVKit 的系统镜像（固件）不在 CI 中构建：它依赖不随仓库分发的第三方底包；固件仍按 [docs/FIRMWARE.md](docs/FIRMWARE.md) 的流程单独发布。
- 版本规则：标签 `v<versionName>` 必须与 `app/AndroidManifest.xml` 一致；versionCode 从 manifest 读取。

仓库 Secrets：`TVKIT_KEYSTORE_BASE64`、`TVKIT_KS_PASS`、`SFTP_PASSWORD`，可选 `SFTP_USERNAME`（默认 `wzmwayne`）。SourceForge 目标目录 `/home/frs/project/tvkit/apk/`。

## 许可

本项目源码以 MIT 许可证发布，见 [LICENSE](LICENSE)。第三方组件许可见 [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md)。

## 声明

- 本仓库不包含任何 Amlogic 固件镜像、Android GSI 底包、GMS/Google 专有 APK、Android SDK/NDK 二进制或 Amlogic 刷机工具二进制。
- 与 Google、Amlogic 及其关联公司无任何隶属或背书关系；相关商标归各自权利人所有。
- 设备上的 rootd 默认将 SELinux 设为 permissive 并启用 ADB 5555（可在“工具箱 → 调试与 Root”关闭）；请仅在可信网络与自有机型上使用。
