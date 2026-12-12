# ezShare 与 CamFerry 数据模型兼容性评估

[首发目标 1.0.0](release-1.0.0.md)，支持两种只读接口 · [模拟验证](protocol-validation.md) · 已实测部分功能，见[实卡回归](unified-provider-verification.md)

当前 [API 1 基座](host.md) 已有只读目录和原件接口。[核心模型](data-model.md) 已能表达媒体、资源、会话游标及增量检查点。自动发现调度、视频导入和上传尚未接入。建议先验证只读照片浏览和原件导入。

下文保留针对 ezshare_lite1.0.92.apk 的静态分析与[目标协议边界](platform.md#协议边界)。落地时 ContainerId 对应 Folder.id，PageCursor 对应 Cursor，thumbnail 对应 PREVIEW。卡端路径应拆分为 folder 与 objectId，下载 URL 只在会话内解析。缺少可靠卡标识或文件代际时，需限制跨会话去重。[GX85 专用模型](../camera-core/src/main/kotlin/com/kitsch/gx85sync/protocol/Models.kt) 中的 Panasonic 规则不适用于 ezShare。

## 1. 能力边界

| 使用场景 | 目标模型覆盖程度 | 接入方式或缺口 |
| --- | --- | --- |
| 识别卡及固件分支 | 可表达 | 一个 EzShareAdapter 内部选择 HTTP 入口，按会话声明已验证能力 |
| 多目录、分页和缩略图 | 可表达 | 使用 ContainerId、PageCursor 和 thumbnail 资源，明确根目录如何返回子容器 |
| JPG、多品牌 RAW、双格式 | 可表达 | 每个原件独立建 CameraAsset，实际可保存格式由宿主决定 |
| 断线后重试 | 已有设计 | 重新识别设备、介质和文件代际，重新获取 URL |
| 从指定字节续传 | 需细化接口 | 传递起始偏移量，验证服务端实际返回范围 |
| 自动发现新增照片 | 需扩展 | 另设持久化检查点，保留分页游标的会话限制 |
| 视频和普通文件 | 需扩展 | 增加媒体类别及格式描述，明确预览、导入和存储策略 |
| 上传 | 超出只读会话范围 | 单独设计写入能力、目标路径、冲突处理和用户授权 |

## 2. 适配器如何映射数据

卡默认地址为 `192.168.4.1`。客户端先查 `/client?command=devicemac`，再按结果尝试 `/pdclient.cgi`。适配器应核对响应结构，避免把普通 HTTP 页面误识别为卡。两条分支共用宿主模型。

| 操作 | /client | /pdclient.cgi |
| --- | --- | --- |
| GetFolders | FolderType、time | FolderType |
| GetFiles | folderDir 取 name，附 folderFlag、time | folderDir 取 path |
| maxtime | 无额外参数 | filetype=0 |
| Getallfiles | fileType、ctime、可选 filename、time | filetype、filetime、可选 filename |

GetFiles 两侧均带 showFileType、pageId、pageNum。相册调用从第 1 页开始，常用每页 200 条。客户端附加的 time 是手机当前毫秒值，增量查询的 ctime 或 filetime 来自卡，两者不可混用。

| 卡端数据 | 宿主表示 | 处理原则 |
| --- | --- | --- |
| folder 的 name、path、type、fileCount | 容器、标题、可选总量 | 保留协议所需的路径和目录标志，跨目录同名文件独立处理 |
| photo 或 file 的 name、type | CameraMedia 和 CameraAsset | 保留建议文件名，未知 type 不推断为照片 |
| fileSize | CameraAsset.byteLength | 单位及可靠性经实卡核实后用于长度校验 |
| createTime | 适配器原始时间值 | 先用于协议排序。确认语义前不填拍摄时间，不当作 Unix 秒 |
| thumbURL、imgURL | 缩略图、候选原件 | URL 留在会话内。检查实际文件类型和来源，只有缩略图时禁用原件导入 |

### 身份与配对

网络设备是提供 HTTP 服务的卡，存储身份描述当前介质，拍摄设备可来自 EXIF。同一张卡换相机后，照片可能来自不同机型。设备键沿用 CameraDevice.deviceKey，拍摄机型只作为可选元数据。固定 IP、热点名称和机型均不足以确认卡身份。

例如下列文件来自同一张卡。表中路径仅为示例。

| 文件 | 预期结果 |
| --- | --- |
| DCIM/100_PANA/P1000123.JPG | 建立 JPEG 原件，缩略图另记 |
| DCIM/100_PANA/P1000123.RW2 | 目录、主文件名及拍摄证据一致时并入同一媒体，独立记录导入状态 |
| DCIM/101_PANA/P1000123.JPG | 建立另一媒体，保留两个同名原件 |

跨页或后续刷新才发现 RAW 时，保留已有 JPEG 资源身份。配对证据不足时分开展示。路径复用时结合大小、时间等线索核对文件代际。若仍无法确认，避免自动跳过、覆盖或续写旧文件。

## 3. 跨会话增量同步

PageCursor 只回答当前目录的下一页在哪里。SyncCheckpoint 记录上次已可靠处理到哪一项，由宿主持久化，适配器解释内容。以下为建议契约，尚未加入 camera-api。

```kotlin
data class SyncCheckpoint(
    val adapterId: AdapterId,
    val deviceKey: String,
    val storageKey: String?,
    val scope: String,
    val version: Int,
    val opaqueToken: String,
)
```

scope 区分查询范围和文件类型。ezShare 的令牌可保存卡端时间整数及文件名。客户端先比较时间，同一时间再按忽略大小写的文件名比较。保留原始名称，在生成请求时编码一次。协议是否会返回边界项仍需实测。

1. **首次连接**。仅跟踪新照片时，用 maxtime 建立基线。需要导入历史时，先记录基线，再分页扫描，最后从基线补查扫描期间的新增项。
2. **发现新增**。用 Getallfiles 查询，按资源身份和代际去重。同一时间返回多张照片时，处理完整批次后再推进检查点。
3. **提交进度**。先把待导入资源可靠写入可恢复队列，再提交检查点。若无法保证队列恢复，则等对应文件校验和发布完成后提交。崩溃重放允许重复发现，不能漏掉未处理项。
4. **失效与回退**。设备、介质、查询范围或令牌版本变化时重新核对。身份不明、卡时间回拨或边界行为不可靠时回退到目录扫描。定期核对目录，以发现补拷的旧照片。

该接口只用于发现新增候选。静态分析尚未证明它能报告删除、重命名或覆盖，不能据此删除宿主照片。

## 4. 传输与文件类型

- **续传**。客户端会发送 Range 请求。建议仅在确认同一原件且收到 206、Content-Range 起点与本地偏移一致时追加。返回 200 时从头写入新临时文件，范围错误时中止并重新核对。最终按完整文件长度和格式校验。
- **类别**。建议 CameraMedia 增加可选 mediaKind，覆盖 photo、video、file、unknown。CameraAsset 继续分别记录源格式、交付格式、扩展名和转换情况。未支持的文件可展示并说明无法导入的原因。
- **上传**。样本中可见 POST /upload，采用 multipart/form-data，包含 time、dir 和 upload-file。尚未确认支持的固件及写入权限。首版不声明上传能力。

## 5. 验收清单

| 测试 | 通过条件 |
| --- | --- |
| 两种入口、中文目录、空格及特殊字符 | 参数大小写正确，路径只编码一次，能打开对应目录 |
| 超过 200 项、分页重叠、跨页 JPG/RAW | 无遗漏和重复，配对不改变已保存资源的身份 |
| 同秒连拍、重复返回边界项、进程退出后恢复 | 所有新增资源都进入队列，同一原件只发布一次 |
| 同一热点地址换卡、同路径替换文件 | 不复用错误检查点，不向旧临时文件追加新内容 |
| 断线后返回 206、200 或错误范围 | 分别正确续传、从头下载或停止，损坏文件不发布 |
| 仅缩略图、未知格式、无可信拍摄时间 | 不把预览当原件，不伪造拍摄时间 |

已有本地模拟测试覆盖请求拼接、特殊字符、增量参数和基础下载。上述宿主行为及真实固件响应尚未验证。实卡验证时记录卡型号、固件、入口、响应编码和范围读取结果，公开样例移除设备标识、私人文件名及访问凭据。

### 目录与照片时间

旧版实卡的 GetFolders 只返回 name 和 fileCount。插件优先读取目录修改时间 modifiedAt（毫秒）。缺失时，在每页共用的 1.2 秒预算内串行请求各目录第一条 GetFiles 记录，提供 firstPhotoAt。基座将其标为“首张照片”，空目录或超时显示“未提供修改时间”。

旧版 GetFiles 的 createTime 是 FAT 本地日期和时间，高 16 位为年月日，低 16 位为时分及两秒计数。实测 1566286456 对应 2026-10-27 20:19:48，与 ARW 的 EXIF 相差一秒。资源版本仍使用原始数值，避免时间格式变化影响导入去重。
