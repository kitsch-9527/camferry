# LUMIX GX85 连接笔记

GX85 插件的[首发目标](release-1.0.0.md)为 **1.0.0**。示例设备标识已经替换。

## 已验证的 GX85 协议

- 相机直连 AP：`GX85-xxxx`，相机 `192.168.54.1`，手机 `192.168.54.x`
- SSDP 单播：`M-SEARCH` -> `192.168.54.1:1900`
  - `ST: urn:schemas-upnp-org:device:MediaServer:1`
  - 应答 `LOCATION: http://192.168.54.1:60606/020000ABCDEF/Server0/ddd`
- 描述文档真实路径：`/<MAC>/Server0/ddd`（MAC 来自 SSDP/BSSID）
  - ConnectSync 硬编码的 `/Lumix/Server0/ddd` 在 GX85 上返回 404
- DLNA Browse：`POST http://<ip>:60606/Server0/CDS_control`
  - 必须带 `xmlns:pana` + `<pana:X_FromCP>LumixLink2.0</pana:X_FromCP>`
  - `ObjectID=0`、`BrowseDirectChildren`、每页最多 50
  - 相机在 rec 模式返回 SOAP `701`，需要进入回放
- DIDL `<res>` URL 直接下载（通常是 `:50001/DO<id>.JPG`）
  - 本机照片会同时给 `CAM_RAW_JPG`（原图 JPG）、`CAM_TN`（缩略图）、`CAM_LRGTN`（大缩略图）、`CAM_RAW`（RW2）
  - `PANASONIC.COM_PN=UNKNOWN_DATA` 是其他相机照片，KDM 服务器会 404
- 相册列表缩略图优先用 `CAM_TN` / `CAM_LRGTN` 的 `<res>` URL；其他相机照片没有缩略图资源，显示占位

## 官方 App 模式（accctrl）

相机在 “Remote Shooting & View / 等待智能手机应用程序” 状态下，会要求先完成官方 App 的访问控制握手。App 默认开启这个模式：

- 客户端 UUID：`4D454930-0100-1000-8001-<12 hex>`，首次生成后持久化
- 请求：
  `GET /cam.cgi?mode=accctrl&type=req_acc&value=<uuid>&value2=<Build.MODEL>`
- 答 `ok_under_research` 时表示相机在等用户确认，App 每秒轮询；相机屏幕会提示“接受远程控制”，按“允许/OK”
- 答 `ok` 后尝试 `cam.cgi?mode=camcmd&value=playmode`；授权返回第五字段时，后续相机请求携带 `X-SESSION_ID`。前台读取遇到 701 尝试恢复回放，失败时保留授权。后台探测不切换模式
- “断开相机”或设置里的“释放相机访问”会发 `type=req_acc_can&value=<uuid>`
- 如果相机在 **Playback on TV** 模式，accctrl 可能返回 `err_non_support`，App 会按 DLNA 模式继续；也可以在设置里关闭官方 App 模式


### 会话与原片读取

松下插件在 original 计划中按需提供 cameraSession。主程序只向已核对的相机主机发送 X-SESSION_ID，禁止跟随重定向。会话字段只在内存中使用，不写入导入记录或日志。四字段授权响应继续使用无会话头的请求。后台 probe 读取失败时返回 probeFailed，保留当前连接，等待下次探测或用户手动刷新。
