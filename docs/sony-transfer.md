# Sony α7S 一代传输验证

Sony α7S 一代插件的[首发目标](release-1.0.0.md)为 **1.0.0**。1.5（构建 5）是内部开发版本。支持 ILCE-7S 的「发送到智能手机」，仅导入 JPG。依据为本地 Imaging Edge Mobile 7.7.0 的静态分析和模拟响应。实机已验证普通浏览模式。推送模式已验证选片、资源读取和开始、取消通知。

## 协议

- 原厂 DeviceDescription 分别解析 ContentDirectory 与 XPushList 的 controlURL。插件只访问当前设备的 HTTP 地址。普通模式从 0 浏览，推送模式从 PushRoot 浏览，返回的子目录 ID 原样回传。
- 原厂 CdsCopyAction 在选定容器后调用 X_TransferStart、X_GetPushRoot。AbstractCopyAction 在文件进度回调中发送 X_TransferProgress，字段为 NumTotal 和 NumTransferd。结束用 X_TransferEnd，ErrCode 成功 0、错误 1、取消 2。原厂部分失败也可能报 0，影渡对未完整保存的批次保守报 1。
- 基座 API 1 可选 IMPORT_EVENTS 只在插件声明时调用 importEvent，Bundle 包含 session、event、total、saved。事件为 START、PROGRESS、COMPLETE、FAILED、CANCELLED。一次队列处理期间按会话汇总，新增文件可增加总数。进度按成功保存或确认已保存的资源数计算。设备通知失败会记录日志，文件结果以本地校验和发布为准。旧基座忽略此能力。
- 预览按 JPEG_TN、JPEG_SM、JPEG_MED 排序。大 JPEG 标记 DELIVERED，单凭 ARW 文件名无法证明交付 RAW。双格式选片要求同一媒体提供可读取的两种资源。

## 模拟

在项目根目录运行以下命令，使用 Debug 插件和测试模拟器。地址输入 127.0.0.1:18485/desc。模拟 ARW 只有测试文件头和填充字节，仅用于验证传输。

```sh
python3 examples/transfer/fixture.py --sony-push --sony-raw --photos 41 --delay 1
```

另一个终端执行 `adb -s emulator-5590 reverse tcp:18485 tcp:18485`，序列号按实际模拟器调整。去掉 --sony-push 可测普通浏览。

## 防休眠实测

原厂推送流程中能确认文件级进度通知，未确认周期性防休眠指令。单文件长时间读取期间没有额外的进度通知。保持原有机身电源设置，记录固件、自动休眠时间、连接模式及空闲断开时间。分别测长单文件和连续多文件，使总时长超过空闲断开时间，再测试手机切后台、熄屏和取消。核对机身传输画面、最后成功请求、断开时刻、手机文件长度与哈希。区分机身休眠、正常结束后退出热点、手机冻结插件和网络切换。若机身只有普通浏览模式，单独记录该模式的结果。

## 2026-12-12 普通浏览实测

OPPO PGU110 连接 ILCE-7S，192.168.122.1 自动发现成功。当前会话为 SESSION，仅声明 BOUND_TRANSFER。根下经过两层单一目录，再出现 22 个子目录，首个子目录两张照片。预览 13,892 字节，样本提供 JPEG_TN、JPEG_SM、JPEG_LRG。测试读取的 JPEG_LRG 为 1616 × 1080、422,512 字节，同次输入流与手机发布文件 SHA-256 一致。同会话重复提交与重连通过。

相机多次交付同一 JPEG 时曾在偏移 288、1358 处产生差异。样本从偏移 8192 开始的非 APP 数据一致。实机测试对每次下载单独计算 SHA-256，原件另保留二次读取比对。当前模式未触发 XPushList，未验证 ARW、全尺寸原图或超出休眠阈值的连续下载。

## 全部照片与原图选择

原厂 Imaging Edge Mobile 7.7.0 的 GetLeafContainer、GetItems 分层读取目录。CdsItem.getTransferImageUrl 按原图、大图、小图选择资源，BrowseResponseItem.getUrl 将原图映射到 PN_ORIGINAL。CdsItem.getTransferImageFileName 对 ARW 来源使用 JPG 后缀。

影渡在 Sony 插件内从目录和照片的尾部按需取页，向基座返回一个连续相册。媒体 ID 包含父目录，避免不同目录同号冲突。照片总数在遍历完成时确定。JPG 优先使用设备提供的无转换标记原图，JPEG_LRG 可作预览。ARW 来源的 JPEG_LRG 按 CONVERTED 保存，当前 Sony 插件仅接受 image/jpeg 资源，忽略其他文件类型。

2026-12-12 同机复测共 158 张，连续分页拍摄时间逆序检查通过。65 张提供原图 JPG，93 张提供转换 JPG。一次队列导入两张，原图 3232 × 2424、3,734,528 字节，复读 SHA-256 一致。转换 JPG 1616 × 1080、427,610 字节。未发现可下载的 ARW 资源。

## RAW 路径核对

在「发送到智能手机 → 在智能手机上选择」实测，通过 SSDP 查询 ssdp:all、ContentDirectory 和 ScalarWebAPI。设备描述为 MediaServer:1，standardCDS 为 5.0，PhotoRoot 下返回一个容器。ContentDirectory 声明 Browse、GetSearchCapabilities、GetSortCapabilities、GetSystemUpdateID。ConnectionManager 的 GetProtocolInfo 返回的图片格式只有 image/jpeg。DigitalImaging 的服务描述未发现动作。当前模式没有公布 ScalarWebAPI 的 avContent。

Imaging Edge Mobile 7.7.0 的 WebAPI 分支在 ContentInformation 中读取 content.original 数组，以 stillObject 区分 jpeg 和 raw，保存各自的 url 和 fileName。RemoteContent.getTransferImageUrl 选择对应格式的原件，Copy.canCopyOriginalRawImage 先确认资源存在。另一条 PTP 路径在 TransferFile 中区分 PTP_OFC_SONY_RAW 与转换尺寸。两条路径均需机身提供对应服务和对象。验证时先核对设备描述和支持方法，再核对原件格式、长度、文件头与复读摘要。

[ILCE-7S 手机传输说明](https://helpguide.sony.net/ilc/1420/v1/en/contents/TP0000301907.html) · [USB 模式说明](https://helpguide.sony.net/ilc/1420/v1/en/contents/TP0000226675.html)

### 智能遥控模式实测

2026-12-12，ILCE-7S 进入 Smart Remote Control SR/2.21，getApplicationInfo 返回版本 2.0.0。手机重新连接热点后，通过 SSDP 发现 Basic:1 和 ScalarWebAPI:1。设备描述列出 guide、accessControl、camera，未列出 avContent。getMethodTypes 没有 getSourceList、getContentList 或 setCameraFunction。startRecMode 返回 0，待拍后再次查询 getAvailableApiList，出现取景与拍摄模式相关方法，仍无卡内对象枚举。getSupportedPostviewImageSize 和 getAvailablePostviewImageSize 返回 Not Available Now。stopRecMode 返回 0。没有触发拍摄。该结果限于这台机身及当前遥控应用版本。

「发送到电脑」属于单独的无线备份模式，使用接入点和电脑端注册，尚未实测。[机型手册](https://helpguide.sony.net/ilc/1420/v1/en/print.pdf#page=191)

### 原厂 Android 模式分派与 PTP/IP

Imaging Edge Mobile 7.7.0 的 EnumControlModel 有八个具名分支，另有 Unknown。DeviceDescription.getControlModel 根据设备描述分派。DLNA 分为手机选片与机身推送，ScalarWebAPI 分为 RemoteShooting、ContentsTransfer、Pairing、ContentsSync，PTP/IP 分为 PtpIpRemoteShooting 与 SelectFunction。配对和同步还有独立的 contentSync 服务条件。

DeviceDescription 遇到 DigitalImaging 服务会读取其 SCPDURL 中的扩展字段。ILCE-7S 固件 3.20 本轮实测 X_DigitalImagingDeviceInfo 仅含 X_DeviceInfo 下的 X_ModelName、X_FirmwareVersion、X_Category。未见 X_PTP_Information、X_PTP_Versions、X_PTP_MediaServerSupport 或 X_PTP_PairingNecessity。原厂应用在符合条件的设备上通过 MTP 任务调用 PTP/IP 的 GetObjectHandles 和 GetObject。EnumObjectFormatCode 的 PTP_OFC_SONY_RAW 为 45313（0xB101），原尺寸与缩小转换由 MtpObjectDownloader 和 TransferFile 区分。不能由手机端存在这段逻辑推断本机支持无线 RAW。

## JPG 传输范围

当前仅使用相机「发送到智能手机」。在手机上选片时，逐项查询 93 个 ARW 来源的 BrowseMetadata，均未发现额外资源。机身选片时，XPushList 的 X_TransferStart、X_GetPushRoot 和取消 X_TransferEnd 均返回 HTTP 200。抽样 ARW 的三种交付文件均为 JPEG，尺寸 160×120、640×428、1616×1080。模拟批量测试同时提供 JPG 原图、ARW 来源的转换 JPG 与合成 RAW，预期仅导入两个 JPG。
