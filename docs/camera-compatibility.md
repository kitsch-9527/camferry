# GX85 Sync 相机兼容性说明

> 适用项目：`GX85Sync`（Android，Kotlin + Jetpack Compose）  
> 文档定位：说明当前版本实际支持和理论兼容的相机范围、与官方 Panasonic Image App 的差异、GX9 等同代机型注意事项，以及新机型自测排查方法。

---

## 1. 核心结论

- **是否只支持 GX85？**  
  **不是。** 代码没有硬编码只允许 GX85 连接；厂商校验只判断设备描述中的 `manufacturer` 包含 `Panasonic` 或 `Leica`。
- **是否和官方 Panasonic Image App 支持的机器完全相同？**  
  **不完全相同。** `GX85Sync` 的支持范围是官方 **Image App 机型列表的一个子集**：重点覆盖走 **Wi-Fi 直连 + `LumixLink2.0` DLNA 根目录 + JPG/RW2** 的松下静态相机，不支持摄像机视频传输、蓝牙/NFC 配对、极老初代协议以及双卡槽切换。
- **当前验证状态**  
  目前仅在 **DMC-GX85（固件 1.30）** 上完成真机全链路实测；其余兼容结论均基于协议代码与官方 `ImageApp.apk` 逆向分析推导，仍需真机验证。

---

## 2. 当前实现的协议边界（决定能连哪些机器）

以下实现细节直接决定了 `GX85Sync` 的兼容边界：

| 环节 | 当前实现 | 对应代码 | 兼容性影响 |
| --- | --- | --- | --- |
| **网络绑定** | 按配置的相机 IP（默认 `192.168.54.1`）取前 3 段作为 `/24` 网段前缀，查找并 `bindProcessToNetwork` | `net/CameraNetworkMonitor.kt`、`protocol/Constants.kt` | 相机直连若不是 `192.168.54.1`（或通过路由器连接），需在设置页手动修改相机 IP |
| **设备发现** | 向相机 IP 单播 SSDP `M-SEARCH`（`urn:schemas-upnp-org:device:MediaServer:1`）动态解析 `LOCATION`，并兜底尝试 `/<MAC>/Server0/ddd`、`/Lumix/Server0/ddd`、`/Server0/ddd` | `net/SsdpClient.kt`、`data/CameraRepository.kt` | 不依赖硬编码路径，避免类似 ConnectSync 在 GX85 上 404 的问题；但不做局域网组播扫描 |
| **厂商校验** | 检查 UPnP XML 的 `manufacturer` 包含 `panasonic` 或 `leica`（忽略大小写） | `protocol/DescriptionParser.kt` | 不限具体型号，松下 LUMIX 及同方案徕卡贴牌机均可放行 |
| **访问控制握手** | 默认走官方 App 握手 `cam.cgi?mode=accctrl&type=req_acc`，轮询等待相机按“允许/OK”，成功后切 `playmode`；若返回 `err_non_support` / `err_unsuitable_app` 则自动降级为纯 DLNA | `protocol/CamCgiClient.kt`、`data/CameraRepository.kt` | 同时兼容需要授权握手的“远程拍摄与查看”模式及无需握手的 Playback on TV / DLNA 模式 |
| **相册浏览** | 固定发送 `ObjectID=0`、`BrowseDirectChildren`、`<pana:X_FromCP>LumixLink2.0</pana:X_FromCP>`，仅解析直接 `<item>` | `protocol/DlnaClient.kt`、`protocol/DidlParser.kt` | 单卡槽且根目录直接出图表的机型最稳；不支持 `<container>` 递归与双卡槽切换 |
| **文件过滤与下载** | 支持下载 **JPG** 与 **RW2**（`JPG` / `RW2` / `JPG+RW2`）；要求 `protocolInfo` 包含有效的 `PANASONIC.COM_PN`（排除 `UNKNOWN_DATA` 与缩略图标签）且 URL 以 `.jpg`/`.jpeg`/`.rw2` 结尾 | `protocol/Models.kt` | 不支持 MP4 / MOV / AVCHD 视频；其他相机拍摄被标为 `UNKNOWN_DATA` 的文件无法通过 Wi-Fi 下载 |

---

## 3. 机型兼容性分层清单

### 3.1 已真机验证

- **Panasonic DMC-GX85**（固件 `1.30`，`X_CamCategory=MirrorlessILC`）
  - SSDP、描述文档（`/<MAC>/Server0/ddd`）、`accctrl` 握手、`playmode`、DLNA 分页浏览、缩略图加载、JPG/RW2 原图下载均已验证。

### 3.2 理论上高度兼容（未真机实测）

凡满足以下条件的机型，理论上均可直接连接并同步 JPG / RW2：
1. 官方配套 App 为 **Panasonic Image App**；
2. 支持 **纯 Wi-Fi 直连**（无需强制蓝牙配对即可开启相机热点）；
3. 属于 **单 SD 卡槽** 静态相机，且开放标准 `MediaServer:1` + `LumixLink2.0` + `ObjectID=0`。

典型代表：
- **DC-GX9 / 日版 DC-GX7MK3**（重点说明见第 5 节）
- **同代单卡槽微单**：`DMC-GX80` / `DMC-GX7MK2`（GX85 的欧洲/日本型号）、`DMC-GX8`、`DMC-G7`、`DMC-G85` / `G80`、`DMC-GF7`、`DMC-GF8`、`DC-GF9` / `GX850`、`DC-GF10` / `GX880`、`DMC-GH4`、`DC-G100` 等
- **同代卡片机 / 便携机**：`DMC-LX100`、`DC-LX100M2`、`DMC-LX10` / `LX15`、`DMC-ZS100` / `TZ100`、`DC-ZS200` / `TZ200`、`DMC-FZ1000`、`DMC-FZ2500` 等
- **松下方案徕卡贴牌机**：`Leica D-Lux` / `V-Lux` / `C-Lux` 系列（前提是设备描述中的 `manufacturer` 为 `Leica Camera AG` 且走同一套 UPnP/DLNA 接口）

### 3.3 部分兼容或可能受限的机型

- **双 SD 卡槽 Image App 机型**（如 `DC-GH5`、`DC-GH5S`、`DC-G9` 旧固件等）
  - 理论上可以完成 Wi-Fi 连接和基础浏览，但 `GX85Sync` 未实现 `cam.cgi` 的 `current_sd` 双卡槽切换，也未递归子目录容器，可能只显示默认卡槽照片，或无法切换第二张卡。
  - 注：官方 Image App 对 `DC-G9`（固件 `≥ 2.4`）和 `DC-GH5S`（固件 `≥ 1.7`）会主动引导切换至 **LUMIX Sync**。
- **极老一代 LUMIX Wi-Fi 机型**（如 `DMC-GH3` 及初代 `LumixLink` 1.x 机型）
  - 官方 Image App 对 `DMC-GH3` 等早期机型有专门分支逻辑。
  - `GX85Sync` 固定发送 `LumixLink2.0` 且要求资源带 `PANASONIC.COM_PN` 字段；如果老固件返回的 DIDL 缺少该标签，照片会被判定为不可下载。

### 3.4 不支持的机型

- **松下 DV / 摄像机系列**（`HC-*`、`AG-*`，Image App 中归类为 `MovieRemote`，含常规/穿戴/专业机型）：`GX85Sync` 只处理 JPG / RW2 静态照片，不支持 MP4 / MOV / AVCHD(TS) 视频传输。
- **新一代 LUMIX Sync / LUMIX Lab 机型**（如 `DC-S5` / `S5II` / `S5IIX` / `S9` / `GH6` / `GH7` / `G9II` 等）：官方已脱离 Image App 体系，采用新的蓝牙/配对与同步协议，官方 Image App 本身也不再作为主力支持。
- **非松下 / 徕卡品牌相机**（索尼、佳能、尼康、富士、理光、奥林巴斯等）：协议完全不同，且在描述解析阶段会被厂商校验拦截。

---

## 4. 与官方 Panasonic Image App 对比

以下对比基于工作区内反编译的 `ImageApp.apk` 与当前 `GX85Sync` 源码：

| 对比维度 | 官方 Panasonic Image App | `GX85Sync` |
| --- | --- | --- |
| **微单 / 卡片机（`CPRemoteView`）** | 全系列覆盖（`MirrorlessILC` + `Compact`） | 支持同代标准 Wi-Fi + `LumixLink2.0` 机型（目前仅实测 GX85） |
| **摄像机（`MovieRemote`）** | 支持（`Conventional` / `Wearable` / `Vertical` / `SemiPro`） | 不支持 |
| **照片格式** | JPG、RAW（部分机型受限） | JPG、RW2、JPG+RW2 |
| **视频格式** | MP4、MOV、AVCHD(TS) | 不支持 |
| **蓝牙 / NFC 连接** | 支持蓝牙唤醒、蓝牙配对转 Wi-Fi、NFC 碰一碰 | 不支持，仅支持纯 Wi-Fi 连接 |
| **网络发现方式** | Wi-Fi 直连 + 路由器局域网组播发现（`192.168./172./10.`） | 单播探测配置的指定 IP（默认 `192.168.54.1`） |
| **双卡槽与目录浏览** | 支持动态 `ObjectID` 与 `current_sd` 切卡 | 固定 `ObjectID=0`，仅读根目录直接 `<item>` |
| **远程遥控 / 实时取景** | 支持 | 不支持（专注相册同步与本地浏览） |

---

## 5. GX9（DC-GX9 / DC-GX7MK3）专项说明

**结论：GX9 大概率可以直接使用，尚未真机实测。**

1. **协议一致性高**  
   在反编译的 `ImageApp.apk` 中，GX9 与 GX85 **没有任何机型特判**，二者共用同一套 `MirrorlessILC` + `accctrl`（`req_acc`）+ `LumixLink2.0` DLNA 协议。
2. **同样为单 SD 卡槽**  
   不涉及双卡槽切换，固定 `ObjectID=0` 的相册拉取方式与 GX85 一致。
3. **使用时需注意的差异**
   - **必须走纯 Wi-Fi 直连**：GX9 新增了蓝牙（BLE），但 `GX85Sync` 不走蓝牙流程。请在相机菜单里直接开启 **Wi-Fi 连接（不经蓝牙）**，再用手机系统 Wi-Fi 手动连接相机热点（一般为 `GX9-xxxx` 或 `GX7MK3-xxxx`）。
   - **核对热点 IP**：松下相机直连网关通常为 `192.168.54.1`；若手机连上热点后获取到的不是 `192.168.54.x`，请在 `GX85Sync` 的“设置 → 相机 IP”中修改为实际网关 IP。
   - **已知显示与命名瑕疵（不影响功能）**：连接引导文案仍写着 `GX85-xxxx`，下载后的文件名默认固定带 `GX85_` 前缀（定义在 `protocol/Models.kt` 的 `displayNameForId`）。

---

## 6. 在其他 LUMIX 机型上的自测与排查步骤

如果你想在 GX9 或其他未实测的 LUMIX 相机上测试 `GX85Sync`，建议按以下顺序验证：

1. **开启相机纯 Wi-Fi 直连**（进入“连接智能手机 / Wi-Fi 功能”，不要走蓝牙配对向导）。
2. **手机连接相机热点**，并在系统 Wi-Fi 详情中确认手机获得的 IP（通常是 `192.168.54.x`，网关 `192.168.54.1`）。如果网段不同，先到 App 设置页修改相机 IP。
3. **点击“检测相机”**：
   - 若相机屏幕弹出“接受远程控制 / 允许连接”，在相机上按 **允许 / OK**。
   - 若相机处于“在电视上回放 / Playback on TV”模式，可在 App 设置里关闭“官方 App 模式（accctrl）”或等待自动降级。
4. **打开 App 内“日志”页核对 4 个关键节点**：
   - `Network`：是否成功绑定到相机 Wi-Fi 网段；
   - `SSDP` / `Description`：是否成功拿到 `LOCATION` 并解析出 `model`、`fw`、`cds`；
   - `AccCtrl` / `CamCgi`：`req_acc` 与 `playmode` 的返回值；
   - `DLNA` / `DIDL`：Browse 是否返回 `200`（若持续 `701`，按相机播放键 `▶` 后重试），以及 `items` 数量和格式标签。

---

## 7. 后续扩展兼容性的建议方向

若后续计划把 `GX85Sync` 正式扩展为通用 LUMIX 同步工具，可按优先级补齐以下 4 项：

1. **局域网组播 SSDP 发现**：支持路由器同局域网下自动发现相机，不必手动填写相机 IP。
2. **双卡槽与容器递归浏览**：支持解析 DIDL `<container>`，并对双卡槽机型增加 `cam.cgi` 的 `current_sd` 切换。
3. **兼容旧机型 DIDL 标签**：当 `PANASONIC.COM_PN` 缺失但 URL 为标准 `.jpg` 且非缩略图时放宽判定。
4. **动态机型文案与文件名前缀**：使用描述文档中的 `modelNumber`（如 `GX9_`、`G85_`）替代写死的 `GX85_` 前缀与连接提示文案。
