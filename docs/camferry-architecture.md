# CamFerry · 相机摆渡

CamFerry 把相机里的照片经 Wi‑Fi 导入 Android 手机。主流程是连接、选片、导入和查看。首个协议支持 LUMIX Image App 一代设备，目前的真机证据覆盖 DMC-GX85 固件 1.30。开源仓库建议用 `camferry`。应用更新沿用现有 applicationId、证书、已导入目录及记录。中文「相机摆渡」可用于中文官网和介绍页。

产品导航、图标提案、系统相册排查和 Android 8.0 兼容基线见[产品与交互设计](app-redesign.md)。以下定义协议插件、贡献流程与 GitHub 发布架构。

## 1. 模块和依赖方向

参考 libgphoto2 将机型驱动按协议分组，由应用统一调用。GX85 内置，扩展协议按需安装为独立 APK，使用[跨进程接口与 GitHub 分发方案](platform.md)。贡献者提交源码 PR，相同协议只增加机型配置和证据。新的握手、导航或媒体读取规则需要独立适配器。扩展协议独立发版。[libgphoto2](https://github.com/gphoto/libgphoto2) · [gPhoto 兼容列表](https://gphoto.github.io/proj/libgphoto2/support/)

| 模块 | 提供能力 |
| --- | --- |
| `:camera-api` | 纯 Kotlin 数据类型、协议适配器、会话、受限网络和诊断接口 |
| `:camera-lumix-image-app` | SSDP、描述 XML、cam.cgi、DLNA/DIDL 映射和 LUMIX 机型配置，依赖 `:camera-api` |
| `:camera-contract-test` | 可复用测试套件、受控网络假实现、协议 fixture，依赖 `:camera-api` |
| `:app` | 注册适配器、选择 Wi‑Fi、权限、UI、后台导入队列、存储发布、更新和诊断导出 |

`app → camera-api ← camera-lumix-image-app`。App 的注册入口负责组装依赖。适配器通过宿主传入的 `CameraTransport` 访问相机，通过结构化 `DiagnosticSink` 上报事件。宿主验证目标地址与当前相机会话关联，限制连接超时、请求并发和重定向，并在结束会话时取消对应请求。SSDP 可以用宿主的有界 UDP 探测，HTTP 使用当前网络绑定的 socket。GitHub 更新请求由独立的联网客户端处理。

## 2. 协议接口

以下是浏览型适配器内部的 Kotlin 设计签名，外部插件通过 AIDL 桥接，具体 Android 和 HTTP 类型留在模块内部。连接状态可以反复产生，长传输用有界流输出。

```kotlin
interface CameraAdapter {
    val id: AdapterId
    suspend fun probe(context: ProbeContext): ProbeResult
    fun connect(candidate: CameraCandidate, context: SessionContext): Flow<ConnectionEvent>
}

interface CameraSession {
    val device: CameraDevice
    val capabilities: CameraCapabilities

    suspend fun list(parent: ContainerId?, cursor: PageCursor?, limit: PageSize): CameraPage
    suspend fun openThumbnail(item: MediaId, size: ThumbnailSize): CameraStream
    suspend fun openOriginal(item: MediaId, asset: AssetId): CameraStream
    suspend fun close()
}

interface CameraStream : AutoCloseable {
    val mimeType: String?
    val contentLength: Long?
    val source: InputStream
}
```

- **探测**在用户选择的本地网络和目标地址上执行。结果是无匹配、候选或识别失败。候选包含证据等级和短期句柄，只在本次发现中有效。品牌字符串只能作为候选证据，协议验证通过后才建立会话。若多个适配器识别同一个设备，优先采用证据明确的匹配，同等级时让用户选择。探测阶段只读。
- **连接**按 `Connecting → AwaitingCameraApproval / AwaitingPlayback → Ready` 上报，可转入 `Failed` 或 `Disconnected`。每次连接只交付一个 `Ready(session)`，交付前失败或取消由适配器释放握手；交付后由宿主管理生命周期。 `close()` 幂等并设置短超时。
- **浏览**用不透明分页游标。首个请求传空游标，返回项、下一页游标和可选总量；游标只在同一设备、会话和容器中有效。分页重叠时按媒体 ID 合并。会话或目录内容变化导致游标失效时从第一页刷新并保留仍可验证的选中项。
- **读取**通过会话内媒体和资源 ID 取得独立缩略图或原始流，由调用方关闭。取消操作结束流和网络请求。字节数和 MIME 可能未知，宿主仍检查文件格式，已知长度不匹配时记录截断。适配器不感知 MediaStore、文件目录或 Android 权限。
- **错误**共享枚举覆盖 `NetworkUnavailable`、`AuthorizationDenied`、`PlaybackRequired`、`Timeout`、`UnsupportedDevice`、`UnsupportedAsset`、`InvalidResponse`、`StaleCursor`、`SessionLost`。保存失败由宿主追加 `PermissionDenied`、`DiskFull`、`IntegrityMismatch` 和 `PublishFailed`。错误携带阶段、重试策略及可安全记录的协议状态码，由 UI 生成人可读说明。

## 3. 领域数据模型

[ezShare 兼容性评估](ezshare-compatibility.md)说明 Wi-Fi SD 卡的设备身份、目录映射、跨会话增量同步和续传边界。

| 类型 | 建议字段与约束 |
| --- | --- |
| `AdapterDescriptor` | 稳定的 `adapterId`、协议族、接口版本、贡献文档路径。注册时校验 ID 唯一性。 |
| `CameraDevice` | `adapterId`、`deviceKey`、厂商、机型、可空固件。设备标识从协议提供的稳定身份在本机派生，一律不入公开日志。同一型号的不同设备可独立导入。无法稳定确认身份时允许浏览，跨会话去重需要后续确认。 |
| `CameraCapabilities` | 当前设备实际提供的缩略图、媒体格式、分页和容器能力。固件差异和本次浏览结果都可能收窄能力。 |
| `CameraMedia` | `mediaId`、可选容器、标题、可空拍摄时间、零到多个 `CameraAsset`、可选不可导入原因。可导入性在每个资源上计算；Photos 预览与原件是独立资源。 |
| `CameraAsset` | `assetId`、用途 `thumbnail / original`、格式 `jpeg / raw / unknown`，RAW 子格式示例 `rw2`、可选 MIME、大小、建议文件名。格式同时携带实际扩展名，支持未来增加 RAW 变体。下载 URL 只留在适配器的会话映射中。 |
| `CaptureTime` | 有明确时区时保存时间点和来源；只有相机本地时间时保留墙钟时间和来源；无日期时显示未知。UI 可使用导入时间作排序回退，不改写原始 EXIF。 |
| `ImportEntry` | `taskId`、设备身份、媒体身份、资源类型及源文件代际、状态、已接收字节、可空目标 URI、失败码。一张照片的 JPG 和 RAW 分别记录。 |
| `CompatibilityEvidence` | `adapterId`、品牌、机型、固件、连接方式、App 版本、验证日期、能力和结果，按验证元组汇总，链接对应 PR/Issue。 |

任务状态按 `Queued → Transferring → Validating → Publishing → Saved` 推进，失败、取消和等待重连附带原因。队列持久化；下载中的私有临时文件在取消或重启时清理或重新下载。发布前写入持久化任务状态，重启后用媒体 URI 或可确定的目标查找并对账，避免重复索引。保留旧版记录和原照片，迁移时以已存文件与旧记录共同核对，遇到文件名冲突保留不同原件。

## 4. GX85 参考适配器

本仓库已有[相机仓库](../lumix/src/main/kotlin/com/kitsch/gx85sync/data/CameraRepository.kt)、[描述解析器](../lumix/src/main/kotlin/com/kitsch/gx85sync/protocol/DescriptionParser.kt)、[cam.cgi 客户端](../lumix/src/main/kotlin/com/kitsch/gx85sync/protocol/CamCgiClient.kt)、[DLNA 客户端](../lumix/src/main/kotlin/com/kitsch/gx85sync/protocol/DlnaClient.kt)和[DIDL 解析器](../lumix/src/main/kotlin/com/kitsch/gx85sync/protocol/DidlParser.kt)。重构先把这些行为装入参考适配器，通过契约测试保持兼容，再迁移宿主队列。

| 现有协议输入 | 适配器处理 | 统一输出 |
| --- | --- | --- |
| `M-SEARCH` 的 `LOCATION`，描述 XML 中 Panasonic、DMC-GX85、固件 1.30 | 获取描述，解析 ContentDirectory 服务，规范化固件和本机设备身份 | `CameraCandidate` / `CameraDevice`，协议 ID `lumix-image-app` |
| `req_acc` 返回 `ok_under_research`、`ok`、`err_non_support` | 等相机按 OK、进入播放，或走设备支持的纯 DLNA 路径；结束调用 `req_acc_can` | `AwaitingCameraApproval`、`Ready` 或带阶段的错误 |
| `ObjectID=0`、`StartingIndex`、`RequestedCount`、`TotalMatches` | 用 DLNA ContentDirectory Browse，每页最多 50，下一页索引按 NumberReturned 推进；固定根目录反映当前能力 | `CameraPage` |
| DIDL 项同时给 `CAM_TN`、`CAM_RAW_JPG`、`CAM_RAW` | 绑定一张照片的预览、JPG 与 RW2 原件 | `CameraMedia` 及对应资源，UI 可选择 JPG、RAW 或两者 |
| `UNKNOWN_DATA`、SOAP 701、下载截断 | 映射无可用原件、需回放，或校验失败 | 对应不可导入原因及可恢复动作 |

示例使用虚构文件编号，省去 URL 和设备标识。

```json
{
  "adapterId": "lumix-image-app",
  "model": "DMC-GX85",
  "firmware": "1.30",
  "page": {
    "items": [{
      "mediaId": "1730687",
      "title": "173-0687",
      "capturedAt": null,
      "assets": [
        {"assetId": "tn", "role": "thumbnail", "format": "jpeg"},
        {"assetId": "jpg", "role": "original", "format": "jpeg"},
        {"assetId": "rw2", "role": "original", "format": "raw", "rawFormat": "rw2"}
      ]
    }],
    "nextCursor": null,
    "totalCount": 1
  }
}
```

可运行的 [GX85 模拟相机](../examples/gx85/README.md)提供 SSDP、描述 XML、DLNA 分页、缩略图和 JPG 原件。已有 SSDP 描述、cam.cgi、DLNA、DIDL 和下载分页的单元样例。开发初期继续运行 `./gradlew :app:testDebugUnitTest`。参考适配器合入时迁移到共享契约套件，再用可重复的 GX85 模拟端点做端到端验证。

## 5. 第三方贡献、测试和构建

1. **贡献入口**。GitHub Issue Form 收集品牌、型号、固件、连接方式、协议线索、可测试格式和志愿测试人。先判断能否复用现有适配器。机型配置 PR 交映射、最小 fixture、实机结果。新协议 PR 交适配器、fixture、注册项、格式和错误映射，以及明确的支持范围。
2. **本地可复现**。把协议录制转成最小的脱敏输入，保留响应状态、结构和少量可自由分发的样本。GX85 参考已有 MockWebServer 测试，覆盖成功、相机按键确认、播放模式回退、错误响应、分页、资源不可用、流截断、超时、断线、取消和释放。每个新适配器要跑同一套契约，通过差异 fixture 表达协议特性。
3. **PR CI**。GitHub Actions 对所有 PR 执行依赖校验、共享契约、协议测试、Android Lint 和 Debug APK。网络测试指向 fixture，模拟端点地址和样本数据固定。模拟器走 API 26、28、29 和近期系统，覆盖安装、连接、浏览、原件导入、取消和恢复；有 API 27 可用镜像时补跑。模拟器覆盖 Android 回归，另留实体相机验证入口。贡献者从对应提交的 Actions Artifact 取临时 APK，反馈具体设备与固件。PR 构建使用 Debug 签名。
4. **真机门槛**。志愿测试至少验证三次连接/断开、缩略图和跨页浏览、JPG 原件（适用时加 RAW）、断线后可重试、系统查看和文件完整性。每条能力记录单独标为「已验证」「已知受限」或「待验证」。满足自动化而缺真机证据的协议可以进入预览版，兼容表明确列出其待验证范围。
5. **正式发布**。合并前要求契约测试绿灯，新增已验证条目附相应证据。维护者从受保护的 tag 触发签名构建，检查包名、证书、`versionCode`、`minSdk` 和 APK 校验和，再上传到 GitHub Release。签名工作流只读取发布环境凭据。正式页面的兼容数据从同一提交生成，预览版本附本版证据快照。[GitHub Issue Forms](https://docs.github.com/en/communities/using-templates-to-encourage-useful-issues-and-pull-requests/syntax-for-issue-forms) · [GitHub Releases](https://docs.github.com/en/repositories/releasing-projects-on-github/managing-releases-in-a-repository) · [Ente 发布流程](https://github.com/ente/ente/blob/main/.github/docs/app-release.md)

## 6. 自动更新

参考 Obtainium 的发行来源管理。使用签名目录按组件查找 GitHub Releases 附件，避免混用各组件的最新版本。稳定通道默认启用自动检查，设置提供关闭开关和手动检查。触发时机是 App 回到前台且距上次检查达到一天，或用户手动点「检查更新」。相机热点无外网时显示上次检查时间，待有可用互联网再尝试。缓存 GitHub 的 ETag，处理限流、离线和重试。预览通道由用户主动开启并显示版本性质。[Obtainium](https://github.com/ImranR98/Obtainium) · [GitHub Releases API](https://docs.github.com/en/rest/releases/releases#get-the-latest-release)

发布物固定包括通用签名 APK、`release.json` 和 SHA-256。元数据包含发行标签、`versionCode`、`minSdk`、APK 文件名和签名指纹，由构建读取 APK 信息生成。App 仅接受配置中的 GitHub 仓库和对应发行版附件。按版本号和系统版本判断资格，再显示版本说明。用户点下载和安装后，下载到私有缓存，校验大小、SHA-256、包名、版本和与当前安装一致的签名。通过后交由 Android 安装器确认。下载或校验失败可重试；导入进行中保留提示，在队列空闲后允许安装。官网同时提供 APK 直达和 Obtainium 源链接。[Android PackageInstaller](https://developer.android.com/reference/android/content/pm/PackageInstaller)

## 7. 调试日志与 GitHub Issues

入口为「设置 → 帮助与反馈 → 连接诊断」，并在连接和任务失败处增加快捷入口。正常使用记录最近有限条数的结构化事件。用户可按「记录一次问题」启动有时限、大小上限的本地诊断，操作复现后点击停止并预览。参考 Ente Photos 的 App 内导出路径。[Ente 调试日志说明](https://github.com/ente/ente/blob/main/docs/docs/photos/faq/troubleshooting.md)

导出单个可读的 UTF‑8 文本，用 Android 分享表或系统文件选择器保存。包含 App 版本、Android API、机型、固件、适配器、会话内随机关联 ID、各阶段耗时、错误码和文件计数。统一从结构化白名单渲染，在写盘之前去除 SSID、BSSID、IP、MAC、UUID、完整 URL、文件名、URI、EXIF、图片内容以及认证参数。只读事件与传输的分阶段耗时，足以判断卡在连接、下载、写入还是发布。保留期限到期或用户清空时删除诊断文件。

「报告问题」打开 GitHub Issue Form，预填已脱敏的机型、版本和错误摘要。用户预览后决定是否附上导出的日志。设备申请表和故障表独立，后者包含 Android 版本、相册 App、复现步骤、期望和实际行为。公开 Issue 中只分享预览确认过的摘要或文件。网站提供同一个反馈入口。

## 8. GitHub 官网

用 GitHub Pages 托管静态官网，GitHub Actions 从项目仓库构建。导航为「下载」「兼容机型」「使用帮助」「参与贡献」「GitHub」。首屏展示「把相机里的照片导入手机」、真实界面和稳定版下载按钮，旁边清楚写最低 Android 和首发机型。首版页面只显示已发布的版本与实测状态。[GitHub Pages](https://docs.github.com/en/pages/getting-started-with-github-pages/what-is-github-pages) · [gPhoto 官网源码](https://github.com/gphoto/gphoto.github.io)

| 页面 | 内容 | 数据来源 |
| --- | --- | --- |
| 下载 | 最新稳定版、历史版本、最低 Android、APK 校验和、变更和 Obtainium 链接 | GitHub Releases，构建时生成页面 |
| 兼容机型 | 品牌或型号搜索；每条显示固件、连接方式、JPG/RAW 结果和证据 | 版本化的机型验证记录与 PR |
| 使用帮助 | Wi‑Fi、相机授权、导入、权限与系统相册故障排查；介绍日志导出的字段 | 同仓库文档 |
| 参与贡献 | 申请验证新机型、提交适配器、下载 PR 测试包和报告故障 | GitHub Forms、Actions 和贡献指南 |

官网复用图标和墨绿、浅薄荷的视觉方向。默认中文，重要的下载、机型验证和贡献说明可提供英语版本。网站无账号，使用 GitHub 原生导航与反馈。浏览器读取生成后的静态页面，下载指向对应 Release 的固定版本附件。官网失败时，README 仍直接链接下载与反馈。

## 9. 交付顺序

1. 固化 GX85 协议输入和旧版导入现状，建立 fixture、共享模型与契约。
2. 落地 LUMIX 适配器、网络隔离和 Android 8/9 发布路径，保持现有 GX85 实机链路。
3. 实现新的 UX、诊断导出、PR 测试构建和机型验证数据。
4. 接入签名 Release、自动检查更新和 GitHub Pages。验证安装现有发布版、升级 CamFerry、连接 GX85、导入后仍能访问旧照片和新版照片。
