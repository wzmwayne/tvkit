# 整合固件镜像（外部分发）

> 本仓库与 GitHub Release **不托管任何固件镜像**。本页仅用于记录版本、校验值、下载渠道与刷机说明。

## 版本与内容

- 名称：TVKit_L3A14（S905L3A / UNT403A / Android 14 GSI，基于网络流传的第三方底包修改）
- 构建时间：2027-01-01（内含 TVKit 1.0.1）
- 主要改动：
  - 删除 Google 激活向导/谷歌桌面、PHH 旧 `/system/xbin/su` 等不必要组件
  - 内置 TVKit 1.0.1（桌面置顶与两行布局、应用操作菜单、提示开关/向导/设置/工具箱/受管 root/tvkeyd 按键代理）
  - 系统仅保留 Thorium WebView 159（arm32）与对应提供者覆盖层；AOSP WebView 已从镜像移除
  - 新开机 Logo 与启动动画；system 分区扩展并重新打包
- 底包与第三方组件（Amlogic 固件、Android/GSI、原厂/厂商应用、第三方应用等）版权归各自权利人所有；本项目仅提供修改部分与整合打包，非官方版本。

## 底包来源说明

- 本镜像使用的底包来自网络流传的第三方改包/原包，**无法追溯最初来源与原作者**，其许可与再分发授权无法确认。
- 本项目不主张底包、Android/GSI、Amlogic 固件、厂商应用及第三方应用（如 Thorium WebView、GMS/Google 应用等）的任何权利；这些内容的版权归各自权利人所有。
- 因此：本镜像仅作为个人自有设备的学习/测试/备份用途，禁止商用；如任何权利人认为链接或内容不当，请联系维护者，我们会立即移除。

## 下载

渠道策略：仅使用 **SourceForge** 作为外部固件下载渠道（不使用主流大网盘）：

- 文件页面（SourceForge Files）：https://sourceforge.net/projects/tvkit/files/firmware/
- 文件下载页：https://sourceforge.net/projects/tvkit/files/firmware/TVKit_L3A14.7z/download
- 镜像直链下载（会跳转到 SourceForge 镜像）：https://downloads.sourceforge.net/project/tvkit/firmware/TVKit_L3A14.7z
- 项目页：https://sourceforge.net/projects/tvkit/
- 文件名：`TVKit_L3A14.7z`（内含 `TVKit_L3A14.img`）
- 固件说明 README（SourceForge 同目录）：https://downloads.sourceforge.net/project/tvkit/firmware/README.txt
- 上传时间：新镜像（已移除 AOSP WebView）已构建，待上传 SourceForge；上传后更新本行。

说明：
- huang1111 等小众网盘适合国内分享，但服务规模较小、长期稳定性有限，建议保留 SourceForge 备用镜像并保存好本地压缩包。
- SourceForge 适合作为长期直链/海外镜像，但国内下载速度可能波动；只把它用于文件镜像，源码与文档仍以 GitHub 仓库为准。
- 两个渠道均为公开文件托管，请自行评估底包与第三方组件的版权/合规风险；文件内不包含任何账号、密钥或个人数据。

## 校验值（请下载后核对）

| 文件 | 大小 | SHA256 | MD5 |
|---|---|---|---|
| `TVKit_L3A14.7z` | 675,540,292 B（约 645 MiB） | `d78ea974e421dc9afb6ca37e6a4880dcfb5f6d6116885fb05460741f7e4b97ad` | `fe9c159e434ffd7a3f816c0b9abfba82` |
| `TVKit_L3A14.img`（解压后） | 2,346,257,276 B（约 2.2 GiB） | `0e4a9b2585211b365bb2179bc6d273bd77df4ce4677aba82fef7a4a95cf9a407` | `cf3e1c338c24ec387d658894cf6991a4` |

## 刷机

- 设备：Amlogic S905L3A（UNT403A），Android 14 GSI（armv7 用户态）
- 方式：USB 烧录模式（短接进入，识别后松开）
  - 使用 Amlogic USB 烧录工具/Linux 刷机脚本以 `g12a` 流程写入；完整镜像可用 `aml_image_v2_packer -c` 校验。
  - 选择“擦除/格式化”会清空 `/data`；首次开机进入 TVKit 激活向导（需重新校准遥控器、联网）。
  - **不擦除 data** 时保留已有应用与数据；升级后建议重启一次。
- 不刷机方式见 [NOFLASH_INSTALL.md](NOFLASH_INSTALL.md)；自行嵌入其他镜像见 [EMBEDDING.md](EMBEDDING.md)。
- 刷机有变砖风险，请确保能进入 USB 烧录模式并保留原镜像备份；恢复出厂不会回退 `/system` 版本。

## 免责声明与许可

- 仅供个人自有设备学习、测试、备份使用，**禁止商用**；请于下载后 24 小时内删除。
- 与 Google、Amlogic 及其关联公司无隶属或背书关系；第三方应用/底包版权归原权利人。
- TVKit 自主代码以 MIT 发布（见 `LICENSE`）；第三方组件见 `THIRD_PARTY_NOTICES.md`；WebView 说明见 [WEBVIEW.md](WEBVIEW.md)。
- 若你是权利人并认为内容不当，请联系维护者移除链接。
