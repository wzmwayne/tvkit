# TVKit 内部协议与文件说明

## 1. 按键代理 `tvkeyd`

- 可执行文件：`/system/bin/tvkeyd`（root 运行，init 服务 `tvkeyd`，`seclabel u:r:su:s0`）
- 行为：
  - 通过 EVIOCGRAB 抓取所有 EV_KEY 且无 EV_ABS 的输入设备（含含 REL 的遥控器设备，转发 REL）。
  - 创建 uinput 虚拟键盘：名称 `tvkey`，vendor `0x1209`，product `0x0002`，输出 EV_KEY + EV_REL。
  - Boot 时加载映射配置；非 CAPTURE 状态按映射转发（passthrough）。
- 配置：`/data/system/tvkit/keymap.json`（缺失时回退 `/system/etc/tvkit/keymap.default.json`）

### keymap.json

```json
{
  "version": 1,
  "passthrough": true,
  "virtual": "tvkey",
  "devices": [],
  "maps": [
    { "device": "aml_remote", "linux_key": 103, "type": "key", "name": "DPAD_UP" },
    { "device": "aml_remote", "linux_key": 172, "type": "action", "name": "home" },
    { "device": "*", "linux_key": 139, "type": "key", "name": "MENU" }
  ]
}
```

- `type=key`：转发为 Linux 键名（例如 `DPAD_UP`、`PAGE_UP`、`POUND`、`CHANNEL_UP`）。
- `type=action`：执行动作 `home`、`open_settings`、`open_toolbox`、`launch:<component>`。
- 设备名 `*` 表示任意设备。

### 控制 socket（Linux abstract socket `tvkeyd`）

每行一个命令，响应一行：

| 命令 | 响应 | 说明 |
|---|---|---|
| `STATUS` | `OK ...` | 查询运行状态 |
| `RELOAD` | `OK` | 重新加载 keymap.json |
| `CAPTURE` | `OK capture\n` 后保持连接 | 进入校准捕获；除 MENU 外的按键被抑制，并以 `CAP <base64(device)> <linux_key> <value>` 发送；客户端关闭或超时后恢复 |

## 2. 受管 root：`tvrootd` / `tvsu`

- 守护进程：`/system/framework/tvkit-root.jar` + `/system/bin/tvrootd` 包装脚本（`app_process` 启动 `com.tvkit.rootd.Main`，init 服务 `tvrootd`）。
- 客户端：`/system/bin/tvsu`（非 setuid，连接 abstract socket `tvrootd` 执行命令）。
- 授权：对端 UID 通过 `LocalSocket.getPeerCredentials()` 获取；允许 `uid 0`、`com.tvkit.box` 的 UID（支持延迟解析与按包名兜底），以及 `root_policy.json` 中允许/拒绝的 UID。首次未知 UID 会拉起 `RootRequestActivity` 询问。
- 策略文件：`/data/system/tvkit/root_policy.json`（`{"allowed":[uid,...]}`）。
- 数据目录：`/data/system/tvkit`（keymap、备份、策略）。
- 日志：`/data/local/tmp/tvkit-root.log`；keyd 日志：`/data/local/tmp/tvkeyd.log`。

### 控制 socket（abstract socket `tvrootd`）

所有文件内容、路径与命令参数按 UTF-8 后 Base64 传输：

| 请求 | 响应 |
|---|---|
| `PING` | `OK pong` |
| `EXEC <b64 cwd> <b64 argv0> ...` | `OK <b64("RC=<n>\n" + output)>` |
| `READ <b64 path>` | `OK <b64 bytes>` 或 `ERR notfound` |
| `WRITE <b64 path> <b64 content>` | `OK`（原子写入） |
| `ACTION <b64 name>` | `OK`（`home` / `open_settings` / `open_toolbox` / `launch:<component>`） |
| `ALLOW <uid>` / `DENY <uid>` | `OK` |

未授权请求返回 `ERR denied`。

## 3. 系统文件布局

| 路径 | 说明 |
|---|---|
| `/system/priv-app/TVKit/TVKit.apk` | TVKit 应用（`com.tvkit.box`） |
| `/system/bin/tvkeyd` | 按键代理 |
| `/system/bin/tvsu`、`/system/bin/tvrootd` | 受管 root 客户端/启动脚本 |
| `/system/framework/tvkit-root.jar` | rootd 守护进程 |
| `/system/etc/init/tvkit.rc` | init 服务定义（SELinux permissive + seclabel） |
| `/system/usr/keylayout/tvkey.kl` | 虚拟键盘 keylayout |
| `/system/etc/tvkit/keymap.default.json` | 默认空映射 |
| `/system/etc/permissions/privapp-permissions-tvkit.xml` | 特权权限白名单 |

## 4. 局域网传输（LanServer）

- 端口 `8067`，绑定当前局域网 IPv4；仅页面可见期间运行（`onStart` 启动、`onStop/onDestroy` 停止），进程内单例（重复进入页面不会二次绑定端口）。
- `GET /`：上传页面（内嵌 `assets/lan.html`，使用 XMLHttpRequest，提交后不跳转页面）。
- `GET /status`：当前任务快照 JSON `{active,kind,name,phase,done,total,bps}`，便于页面刷新后恢复进度显示。
- `POST /install`：`multipart/form-data`（字段 `file`，仅 .apk），流式写入临时文件后校验，再通过 rootd 执行 `pm install -r`。
- `POST /upload`：`multipart/form-data`，流式写入临时文件后保存到 `/sdcard/Download/`（重名自动追加序号）。
- 请求体边接收边落盘并上报进度（约 200ms 一次），电视端显示当前任务、百分比、已传输/总量与速度；`Accept: application/json` 时响应 JSON，否则回退 HTML 结果页。
- 单文件上限 1GB；默认无鉴权，仅限可信局域网使用。
