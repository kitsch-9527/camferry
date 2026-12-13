# 影渡插件 API 调用手册

应用与 GX85、ez Share、Sony α7S 插件均计划以 **1.0.0** [首次正式发布](release-1.0.0.md)。Sony 的传输范围见[实机说明](sony-transfer.md)。

本文参考开发基座  **0.4.2（versionCode 11）**，Android 8.0 起，`camferry.API = 1`。基座声明的接口区间为 `[1,1]`。构建号用于安装兼容判断，调用时只传整数 `api=1`。版本依据见 [构建配置](../app/build.gradle.kts)、[基座清单](../app/src/main/AndroidManifest.xml) 和 [API 常量](../camera-core/src/main/kotlin/camferry/Updates.kt)。

开发新插件先读 [实现规范](plugin-implementation.md)。本手册按调用方向分为 [基座会话](#session)、[Android IPC](#ipc)、[GX85](#gx85)、[ez-Share](#ezshare) 和 [排障](#errors)。只实现目录浏览和导入时，使用通用路径即可。

| 项目 | Panasonic GX85 | ez Share |
|---|---|---|
| 正式包名与 authority | `dev.camferry.plugin.gx85` | `dev.camferry.plugin.ezshare` |
| 开发包版本 / 当前最低基座构建 | 1.5 / 6 | 1.5 / 8 |
| 地址 | `192.168.54.1`，IPV4 | `192.168.4.1`，HTTP |
| 基座入口 | ProviderAdapter | ProviderAdapter |
| 插件入口 | [GxProvider](../plugins/gx85/src/main/java/dev/camferry/plugin/gx85/GxProvider.kt) | [TransferProvider](../plugins/transfer/src/main/java/dev/camferry/plugin/transfer/TransferProvider.kt) |
| 数据形态 | 平铺，单条可有 JPG 和 RW2 | 文件夹，每个文件一条，含 JPG、ARW 或 RW2 |
| 资源身份 | DEVICE_ONLY | SESSION，满足条件时可复用已导入文件 |
| 原件传输 | 可选 DIRECT_HTTP 或文件流 | 文件流，可复用完整预览 |

最低构建号只说明安装门槛。以下行为以构建 11 为准，旧版未必识别新增可选字段。正式包、测试通道和隔离调试包的宿主权限名可能不同。

<a id="capabilities"></a>
## 可选能力

以下为工作区 API 1 的增量扩展。缺省使用文件描述符和不透明游标，未知能力忽略。插件不得依赖基座一定会调用增强能力。

| 声明位置 | 字段 | 行为 |
|---|---|---|
| Manifest | camferry.experimental、camferry.autoConnect | 布尔值，缺省关闭。分别用于实验标记和进入目标网络后尝试连接 |
| Manifest | camferry.switch.键 | 独立布尔开关的标签。键以小写字母开头，限 48 个英文字母、数字和下划线。camferry.default.键 指定默认值，缺省开启。连接时读取 Boolean 参数 switch.键 |
| connect.capabilities | ESTIMATED_SIZE | 目录 size 为估算值。有响应长度时按响应长度校验实写字节，无响应长度时仍按目录长度校验 |
| connect.capabilities | IMPORT_EVENTS | 接收 importEvent，批次语义见 [Sony 传输](sony-transfer.md) |
| connect.capabilities | DIRECTORY_STATE | 前台空闲时每 15 秒探测目录。总数或连续两次有效 revision 变化时重新读取，手动刷新始终读取 |
| connect.capabilities | DIRECT_HTTP | 队列在传输前请求 original，目标必须为所连 Wi-Fi 对应的设备 HTTP 主机，不跟随重定向 |
| connect.capabilities | BOUND_TRANSFER | 通过绑定服务维持文件流生命周期 |
| connect | identityScope | 必填。设备和存储身份不确定时使用 SESSION |
| list | total | 可选非负总数，是否继续分页只看 next |
| asset | previewRank | 同一媒体的预览按此整数升序排列，再按 size 升序排列。两者未知时按 0 处理 |

<a id="session"></a>
## 1. 基座内的 Kotlin API

[Camera.kt](../camera-core/src/main/kotlin/camferry/Camera.kt) 定义基座内对象。插件跨进程传输使用下一节的 Bundle、JSON 和文件描述符，无需将这些 Kotlin 对象实现为 Parcelable。

| 调用或属性 | 语义与约束 |
|---|---|
| `Adapter.id`、`suspend connect(address: String): Session` | 用已启用插件包名定位服务。连接前按机型规范化地址，网络和 Binder 访问放在 IO 线程 |
| `Session.source / sessionId / identityScope / origin` | 资源来源、当前令牌、身份范围、发布文件的插件和机型来源 |
| `suspend list(folder: String, cursor: Cursor?, limit: Int): Page` | 首次传空目录和 null 游标，后续原样回传同目录的 `Page.next`。`Page` 包含 folders、media、next |
| `suspend prepare(keys: List<ResourceKey>)` | 默认检查来源。声明 DIRECT_HTTP 后可预解析直传请求 |
| `suspend open(key: ResourceKey, offset: Long): Transfer` | 目前只接受 0。返回 stream、start、可空 total、可空 capturedAt。调用方负责关闭 |
| `close()` | 非挂起函数，仍可能访问 Binder。在最后一个消费者结束后释放，勿提前关闭队列持有的会话 |
| `Media.importable() / Asset.canImport()` | 相册只导入 PHOTO，按角色和交付格式判定。直接调用队列前也要检查媒体种类 |
| `DownloadRepository.enqueueAssets(session, assets, redownload=false)` | 通用插件按 Asset 列表入队，返回 DownloadKey 列表。单资源可用 `enqueue(session, asset)` |
| `Session.collectionState(folder)` | 声明 DIRECTORY_STATE 时调用 probe，否则返回 null |
| `Incremental.changes / SyncStore.commit / discover` | 核心库的增量抽象。两个插件均未注册这些 IPC 方法，不能通过 `call("changes")` 调用 |

**通用调用示例**。以下函数由已获授权的基座调用。示例把流交给测试接收端，实际导入用队列完成校验、去重和发布。若调用者已从 AppContainer 获得活动会话，应复用它，不要另连同一个插件。

```kotlin
import camferry.*
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

suspend fun readFirstJpeg(adapter: Adapter, address: String, sink: OutputStream) =
    withContext(Dispatchers.IO) {
        val session = adapter.connect(address)
        try {
            val root = session.list("", null, 30)
            val folder = root.folders.firstOrNull()?.id ?: ""
            var page = if (folder.isEmpty()) root else session.list(folder, null, 30)
            var found = false
            val seen = mutableSetOf<Cursor>()
            while (true) {
                val asset = page.media.asSequence()
                    .flatMap { it.originals(setOf("JPG")).asSequence() }.firstOrNull()
                if (asset != null) {
                    session.prepare(listOf(asset.key))
                    session.open(asset.key, 0L).use { transfer ->
                        check(transfer.start == 0L)
                        val n = transfer.stream.copyTo(sink, 65536)
                        check(n > 0 && matchesTransferSize(asset.size, transfer.total, n))
                    }
                    found = true
                    break
                }
                val next = page.next ?: break
                check(seen.add(next)) { "游标重复" }
                page = session.list(folder, next, 30)
            }
            found
        } finally {
            session.close()
        }
    }
```

示例只搜索根目录或第一个文件夹，无匹配时返回 false。遍历整卡需为每个目录独立保存游标，根目录自身也可能分页。正式相册按需加载，避免连接时全卡扫描。

<a id="ipc"></a>
## 2. Android 跨进程接口

### 2.1 发现、激活与调用

1. [ComponentManager](../app/src/main/java/com/kitsch/gx85sync/platform/ComponentManager.kt) 根据 `dev.camferry.CAMERA_PROVIDER` 查询已安装包，验签、检查 API 和启用状态。`inventory()` 和 `profile(id)` 可离线调用。
2. 如系统拦截冷启动，用户主动操作后用 `Intent("dev.camferry.ACTIVATE").setPackage(id)` 启动受保护的 Activity。RESULT_OK 表示组件已启动，仍需 connect。
3. 在 IO 线程调用 `ContentResolver.call(base, method, null, extras)`。`base` 为 `content://<插件包名>`。`arg` 为 null，`extras` 为非空 Bundle。成功 Bundle 的 `result` 是 **JSON 对象序列化后的字符串**，失败 Bundle 的 `error` 是可展示字符串。权限错误、插件进程退出和文件打开失败也可能直接抛异常。
4. 每个插件进程只维护一个活动会话。连接成功后列目录、选择资源、读取、关闭。重连后旧 URI、令牌、游标与资源映射统统作废。禁止并发覆盖另一个正在导入的会话。

```kotlin
import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import org.json.JSONObject

fun invokePlugin(resolver: ContentResolver, id: String, method: String, args: Bundle): JSONObject {
    val base = Uri.Builder().scheme("content").authority(id).build()
    val reply = checkNotNull(resolver.call(base, method, null, args)) { "协议未响应" }
    reply.getString("error")?.let { error(it) }
    return JSONObject(checkNotNull(reply.getString("result")))
}
```

该辅助函数用于理解报文，调用前仍须验证插件。以下示例使用同一文件中定义的 invokePlugin，从已验签、已启用且当前无其他会话的 ez Share 插件读取第一批目录。调用方须在 IO 线程执行，不要对基座正在使用的插件另发 connect。

```kotlin
fun firstFolders(resolver: android.content.ContentResolver): org.json.JSONArray {
    val id = "dev.camferry.plugin.ezshare"
    val connected = invokePlugin(resolver, id, "connect", android.os.Bundle().apply {
        putInt("api", camferry.API)
        putString("address", "192.168.4.1")
    })
    val token = connected.getString("session")
    try {
        val page = invokePlugin(resolver, id, "list", android.os.Bundle().apply {
            putString("session", token)
            putString("folder", "")
            putInt("limit", 30)
        })
        return page.getJSONArray("folders")
    } finally {
        invokePlugin(resolver, id, "close", android.os.Bundle().apply {
            putString("session", token)
        })
    }
}
```

以下 JSON 请求块表示 Bundle 键值，按表中类型用 `putInt`、`putString` 或 `putBoolean` 构造。不要把整个请求封装为 JSON 字符串。示例令牌、ID 和地址仅作说明。

### 2.2 方法总表

| method | 输入 Bundle，? 表示可省略 | result 对象 | 支持范围 |
|---|---|---|---|
| `connect` | api:Int，address:String，switch.键:Boolean? | 连接对象 | 全部 |
| `list` | session:String，folder:String，cursor:String?，limit:Int，GX85 另有 total:Int? | 分页对象 | 两者 |
| `probe` | session:String，folder:String | total 和可选 revision | DIRECTORY_STATE |
| `original` | session:String，folder:String，id:String，generation:String，variant:String | 直读参数 | DIRECT_HTTP |
| `close` | session:String | `{}` | 两者 |
| `/asset` | URI 查询参数，模式 r | 只读文件描述符 | 两者，走文件 API |

`query/insert/update/delete` 不提供相册操作。插件安装、同步目录、清缓存、文件删除、选择格式均无对应的相机 RPC。

### 2.3 connect

```json
{"api":1,"address":"192.168.4.1"}
```

```json
{"session":"s1","device":"ezshare-client","storage":"card","identityScope":"SESSION","capabilities":["BOUND_TRANSFER"]}
```

| 返回字段 | 类型 | 解释 |
|---|---|---|
| session、device、storage | String 必填且非空 | 本次令牌、设备标识、介质标识。device 和 storage 参与资源键计算 |
| identityScope | String 必填 | STABLE、DEVICE_ONLY 或 SESSION。未知值解析失败 |
| capabilities | 字符串数组，可选 | 支持 DIRECTORY_STATE、BOUND_TRANSFER、DIRECT_HTTP、ESTIMATED_SIZE、IMPORT_EVENTS。缺省为空 |
| name、model、firmware、category | String 可选 | GX85 设备信息。机型设置和文件来源使用清单中的稳定 model |

### 2.4 list、目录与媒体

```json
{"session":"s1","folder":"","limit":30}
```

```json
{"folders":[{"id":"0:15861027","title":"15861027","firstPhotoAt":1793103588000}],"items":[]}
```

```json
{"session":"s1","folder":"0:15861027","limit":30}
```

```json
{
  "folders": [],
  "items": [{
    "title":"DSC03744.ARW","kind":"PHOTO","capturedAt":1793103588000,
    "assets":[
      {"id":"DSC03744.ARW","generation":"1566286456:14647296","variant":"embedded-small","role":"PREVIEW","format":"JPG"},
      {"id":"DSC03744.ARW","generation":"1566286456:14647296","variant":"embedded-large","role":"PREVIEW","format":"JPG"},
      {"id":"DSC03744.ARW","generation":"1566286456:14647296","variant":"arw","role":"ORIGINAL","format":"ARW","size":14647296}
    ]
  }]
}
```

| 层级 | 字段 | 基座处理 |
|---|---|---|
| 页 | folders、items | 必填数组，可为空。通用路径两者总数 ≤ limit，范围 1–200。GX85 接受 1–200，每次最多返回 100 项 |
| 页 | next | 可选非空字符串，缺省或 null 结束。不以 items 数量代替 next，过滤后可能出现空页 |
| 目录 | id、title | 必填字符串。id 原样传入下一次 list 的 folder，禁止自行拼接路径 |
| 目录 | modifiedAt、firstPhotoAt | 可选正数，Unix 毫秒。优先显示修改时间，后者只标“首张照片”，均缺失显示未提供 |
| 媒体 | title、kind、assets | title 和 assets 必填。PHOTO、VIDEO、FILE、UNKNOWN，未知或缺失的 kind 映射 UNKNOWN。无资源行在通用相册无法形成 ID |
| 媒体 | capturedAt | 可选 Unix 毫秒。没有可靠时间时省略，基座可补充元数据 |
| 媒体 | deviceFingerprint | 可选 64 位小写十六进制字符串，不合格式则忽略。用于已确认来源的稳定导入标识 |
| 媒体 | fullPreview | 可选字符串，必须精确匹配一个 JPG 预览的 variant。只在预览字节就是完整原件时声明 |
| 媒体 | id、generation | GX85 列表额外必填。通用路径从 assets 构造资源键 |
| 资源 | id、generation、variant | 三个非空字符串，大小写敏感。同一照片的不同版本共用对象 ID，文件替换后更新 generation，同代不同用途使用不同 variant |
| 资源 | role、format | 必填。role 使用枚举名，未知值导致整页失败。format 是实际交付的扩展名，使用 JPG、RW2、ARW，无点号 |
| 资源 | sourceFormat、size | 可选源格式及字节数 Long。未知长度省略或 null，负数非法，0 不表示未知 |

| role | 导入行为 |
|---|---|
| ORIGINAL | PHOTO 下已支持的原件格式。RAW 选项覆盖 RW2 和 ARW |
| PREVIEW | 仅浏览。即使 format=JPG 也不生成导入任务 |
| CONVERTED | 仅接收交付为 JPG 的照片，保留源格式，界面提示来源需核实 |
| DELIVERED | 仅接收交付为 JPG 的照片，不据此宣称设备提供了原始 RAW |

### 2.5 读取 /asset 与关闭

```kotlin
fun assetUri(session: camferry.Session, key: camferry.ResourceKey): android.net.Uri {
    require(key.source == session.source)
    return android.net.Uri.Builder().scheme("content").authority(key.source.adapter)
        .appendPath("asset")
        .appendQueryParameter("session", session.sessionId)
        .appendQueryParameter("folder", key.folder)
        .appendQueryParameter("id", key.objectId)
        .appendQueryParameter("generation", key.generation)
        .appendQueryParameter("variant", key.variant)
        .build()
}
```

- 通用路径调用 `openAssetFileDescriptor(uri,"r")`。若 BOUND_TRANSFER 生效，调用 `openFileDescriptor(uri,"r")`，由 [BoundTransfer](../app/src/main/java/com/kitsch/gx85sync/platform/BoundTransfer.kt) 管理绑定。ez Share 实现 `openAssetFile`，返回起点 0、UNKNOWN_LENGTH 的完整管道。GX85 实现 `openFile`。
- 读取到 EOF，处理异常，再关闭流。可靠管道写端失败调用 `closeWithError`。不能以单次 read 大小或 available() 判定完成。禁止向 URI 写入 URL、路径或任意外部主机。
- `close` 发送 `{"session":"s1"}`。成功返回空对象。通用 RemoteSession 在本地阻止重复发送。两个插件都校验活动令牌，重复直接调用可能报会话无效。不要让延迟到达的旧 close 关闭新会话。

<a id="gx85"></a>
## 3. GX85 插件实现示例

### 3.1 基座到插件

```json
{"api":1,"address":"192.168.54.1","switch.officialSession":true}
```

```json
{"session":"g1","device":"uuid:example","storage":"card","identityScope":"DEVICE_ONLY","capabilities":["DIRECT_HTTP","BOUND_TRANSFER","DIRECTORY_STATE"]}
```

- switch.officialSession 控制官方兼容模式，默认开启。插件自行持久化客户端 UUID 并负责相机授权。
- `probe` 探测总数。`list` 的 folder 省略或为空，cursor 是从 1 开始的十进制页码字符串，缺省为第一页。limit 为 1–200，设备请求上限为 100，同一分页序列请保持 limit 一致，total 缺省或负值时重新探测。结果另含 total、page、pages 三个整数。实际可能返回不足 limit 的项目。
- 下面为字段示例，id 代表设备返回的 DIDL item ID。使用响应中的原值，不可根据文件名猜测。不同照片可能缺少部分 variant。

```json
{"session":"g1","folder":"","cursor":"1","limit":10,"total":1}
```

```json
{
  "folders":[],"total":1,"page":1,"pages":1,
  "items":[{"id":"42","generation":"173-0749","title":"173-0749","kind":"PHOTO",
    "assets":[
      {"id":"42","generation":"173-0749","variant":"thumb","role":"PREVIEW","format":"JPG"},
      {"id":"42","generation":"173-0749","variant":"large","role":"PREVIEW","format":"JPG"},
      {"id":"42","generation":"173-0749","variant":"JPG","role":"ORIGINAL","format":"JPG"},
      {"id":"42","generation":"173-0749","variant":"RW2","role":"ORIGINAL","format":"RW2"}
    ]}]
}
```

基座将 variant 视为不透明标识，按角色、交付格式和 previewRank 选择资源。预览走 /asset。原件入队后可在 prepare 请求 original，未取得计划则通过 /asset 传输。

```json
{"session":"g1","id":"42","generation":"173-0749","variant":"RW2"}
```

```json
{"url":"http://192.168.54.1:50001/DO1730749.RW2","agent":"Apache-HttpClient","lengthHeader":"X-FILE_SIZE","dateHeader":"X-REC_DATE_TIME"}
```

[NetworkOriginal](../app/src/main/java/com/kitsch/gx85sync/platform/NetworkOriginal.kt) 检查主机及凭据，用当前相机 Wi-Fi 的 socketFactory 请求，禁用代理和重定向，发送 `Accept-Encoding: identity` 和 `Connection: close`。优先采用指定长度头，再取响应体长度。没有直传计划时使用文件描述符。不要持久化上述 URL。

### 3.2 插件到 GX85

以下为当前代码的设备交互顺序。所有请求只发往用户选择的相机网络。相机端口和资源 URL 以实际描述和 DIDL 为准。

| 阶段 | 请求与解析 |
|---|---|
| 网络 | 找到可路由到目标 IPv4 的 Wi-Fi。插件进程绑定网络，重连前关闭旧会话 |
| 发现 | SSDP 搜索 `urn:schemas-upnp-org:device:MediaServer:1`。尝试 LOCATION，随后按可用条件尝试 60606 端口的设备描述路径。当前 GxProvider 不传 BSSID，常见回退为 `/Lumix/Server0/ddd`、`/Server0/ddd` |
| 授权 | GET `/cam.cgi?mode=accctrl&type=req_acc&value=<uuid>&value2=<手机型号>`，参数分别编码。响应按逗号分隔，首项为结果 |
| 等待 | `ok` 成功。`ok_under_research` 或 `ok_under_research_no_msg` 时提示机身确认，每秒再查一次，最多 60 轮。首答 `err_non_support` 或 `err_unsuitable_app` 时允许 SKIPPED 并继续 DLNA |
| 回放 | GET `/cam.cgi?mode=camcmd&value=playmode`。解析 XML result，遇 err_busy 或 err_reject 最多尝试 5 次，间隔 1 秒。浏览遇 SOAP 701 走仓库的回放恢复流程 |
| 目录 | POST 描述中 ContentDirectory 的 controlURL，常见 `http://192.168.54.1:60606/Server0/CDS_control`。探测请求从 0 取 1 条，读取 TotalMatches。最新页从尾端取区间并按 sortKey 降序 |
| 读图 | GET DIDL res 中的 URL。缩略图和预览按 X-ROTATE_INFO 的 6、8、3 分别转 90°、270°、180°，原件保持字节不变 |
| 释放 | 有活动授权时 GET `/cam.cgi?mode=accctrl&type=req_acc_can&value=<uuid>`，清空索引和令牌，解除网络绑定并清连接池 |

SOAP 示例对应总数 158、每页 10 条的第一页。请求头为 `Content-Type: text/xml; charset="utf-8"`、`Accept-Charset: UTF-8`、`SOAPAction: "urn:schemas-upnp-org:service:ContentDirectory:1#Browse"`、`User-Agent: Panasonic MIL DLNA CP UPnP/1.0`。

```xml
<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"
            s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
  <s:Body>
    <u:Browse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1"
              xmlns:pana="urn:schemas-panasonic-com:pana">
      <ObjectID>0</ObjectID><BrowseFlag>BrowseDirectChildren</BrowseFlag>
      <Filter>*</Filter><StartingIndex>148</StartingIndex><RequestedCount>10</RequestedCount>
      <SortCriteria/><pana:X_FromCP>LumixLink2.0</pana:X_FromCP>
    </u:Browse>
  </s:Body>
</s:Envelope>
```

解析 Result 中的 DIDL-Lite。`CAM_TN` 和 `CAM_LRGTN` 是预览。JPG 候选按 CAM_ORG、CAM_RAW_JPG、CAM_HSP_RAW_JPG、CAM_HSP_JPG、CAM_MPO_JPG 等优先级选取。RAW 识别 CAM_RAW 和 RW2 文件，须通过实际扩展名和可下载性检查。`UNKNOWN_DATA` 不作原件凭据。当前 MediaItem 的 generation 默认使用 title，不能据此保证同名、同 ID 换卡后仍能区分原件。

**实机校验示例**。先从 res 获取原件 URL，再在相机 Wi-Fi 上执行 `curl -sSI --max-time 5 http://192.168.54.1:50001/DO1730749.JPG`。本轮 HEAD 返回 chunked 和 `X-FILE_SIZE: 3734528`。手机文件也是 3,734,528 字节。六个文件的[完整对照](photo-selection-tests.md#gx85-sizes)可用于复核。长度一致只能证明大小相同。HEAD 可用于诊断，正常下载直接读 GET 响应头。

源码见 [CameraRepository](../lumix/src/main/kotlin/com/kitsch/gx85sync/data/CameraRepository.kt)、[CamCgiClient](../lumix/src/main/kotlin/com/kitsch/gx85sync/protocol/CamCgiClient.kt)、[DlnaClient](../lumix/src/main/kotlin/com/kitsch/gx85sync/protocol/DlnaClient.kt)、[DidlParser](../lumix/src/main/kotlin/com/kitsch/gx85sync/protocol/DidlParser.kt)。

<a id="ezshare"></a>
## 4. ez Share 通用文件夹路径

### 4.1 设备识别和分页

[Catalog.kt](../plugins/transfer/src/main/java/dev/camferry/plugin/transfer/Catalog.kt) 中 EzShare 先 GET `/client?command=devicemac`。识别到 mac 节点或属性后使用旧版 client，设备名 ezshare-client。否则 GET `/pdclient.cgi`，要求 dataversion 字段或属性可转整数，设备名 ezshare-cgi。两种响应都使用 `storage="card"`、`identityScope="SESSION"` 和 `BOUND_TRANSFER=true`。

| 行为 | 旧版 /client | /pdclient.cgi |
|---|---|---|
| 列目录 | command=GetFolders，FolderType=0，time 为手机当前毫秒 | command=GetFolders，FolderType=0 |
| folder ID | `type:name`，type 缺省 0 | `type:path`，显示名取 name |
| 列文件 | command=GetFiles，folderDir=name，showFileType=0，pageId，pageNum，folderFlag=type，time | command=GetFiles，folderDir=path，showFileType=0，pageId，pageNum |
| 目录时间 | 读取修改字段，缺失时每页共用约 1.2 秒预算，按目录取第一张照片的 createTime | 支持数值或 ISO 日期修改字段，不执行旧版首张补查 |
| 文件时间 | createTime 按本地 FAT 时间解码，同时保留原始数值作为版本的一部分 | 当前插件只用原值参与版本，不推断拍摄时间 |

IPC 根目录 cursor 默认为 0，首次抓取全部目录并建立索引，后续按偏移截取，next 为 start+limit。打开目录前必须已经列过根目录。文件页 cursor 默认为 0，设备 pageId=start+1，pageNum=limit。原始记录数等于 limit 时返回 next=start+1，整页恰好结束时可能再出现一个空页。文件页保持原 limit。下面是已验证的请求形态，实际 time 动态生成。

```text
GET /client?command=GetFolders&FolderType=0&time=1793103588000
GET /client?command=GetFiles&folderDir=15861027&showFileType=0&pageId=1&pageNum=30&folderFlag=0&time=1793103588000
```

- XML 响应最多 4 MiB。先用 UTF-8，出现替换字符时按 GB18030 解码。拒绝 DOCTYPE 和 ENTITY。取 photo 和 file 节点，过滤非 0 且非空的 type 及未知扩展名。
- id 使用含扩展名的 name，generation 为 `<createTime 或 name>:<fileSize>`。同名主干的 JPG 与 ARW 是两个条目。原件地址取 imgURL，缩略图取 thumbURL。缺地址不生成对应 asset。插件只解析已登记的 `Ref(folder,id,generation,variant)`。
- 修改字段按 modifyTime、modifiedTime、lastModified、mtime 顺序查找。旧版 FAT 日期高 16 位为年偏移、月、日，低 16 位为时、分和两秒计数。`1566286456` 在实卡对应本地 2026-10-27 20:19:48。请求 time 与卡内 createTime 不互换。

### 4.2 预览和原件

| variant | role / format | 插件操作 |
|---|---|---|
| thumb | PREVIEW / JPG | 直接读 thumbURL |
| jpeg-small | PREVIEW / JPG | 旧版有缩略图且原件 ≥ 66 KiB 时，从原件前 66 KiB 提取 EXIF 缩略图及方向，失败退回 thumbURL |
| jpeg-large | PREVIEW / JPG | 使用完整 imgURL 和原件大小，声明 fullPreview。基座验证后可直接打开 jpg 对应的原件并缓存 |
| embedded-small | PREVIEW / JPG | 读 RAW 前 56 KiB，尝试下一 IFD 的小图，必要时另读目录或预览范围 |
| embedded-large | PREVIEW / JPG | 优先复用本次连接缓存的主预览位置，否则先读 8192 字节，然后按范围取嵌入 JPEG |
| jpg、arw、rw2 | ORIGINAL / 对应大写扩展名 | 读 imgURL。实际返回的 variant 为小写，和 GX85 区分 |

[CardPreview](../plugins/transfer/src/main/java/dev/camferry/plugin/transfer/CardPreview.kt) 使用字节闭区间、identity 编码和 206 响应，校验 Content-Range、总长、Content-Length。主预览目录索引按 URL 最多保存 256 项。嵌入 JPEG 可补充方向信息，绝不可当成完整 RAW。设备不支持范围读取时，当前 RAW 预览可能失败，原件可用性应独立判断。

旧版有已知长度且超过 2 MiB 的大文件走分块路径，每次至多 1 MiB。每块要求精确的 `bytes start-end/total`，读取发生 IOException 时重试该块一次，整块读完才写到管道。普通整流路径请求 `Range: bytes=0-`，接受 200 或覆盖完整文件的 206，核对实际读取长度。分块仅在本次打开中生效，插件未提供跨进程断点续传。

更多协议差异见 [ez Share 兼容性记录](ezshare-compatibility.md)。其中的增量命令属于调研记录，目前相册调用 GetFolders 和 GetFiles。

<a id="errors"></a>
## 5. 错误与恢复

插件 call 失败时继续返回 error 文本，可在 Bundle 中附带 errorCode。TIMEOUT、OFFLINE 表示暂时失败，UNAUTHORIZED、SESSION_EXPIRED、MISSING、INVALID_RESPONSE 分别表示授权、会话、资源或响应问题。缺省和未知值按 UNKNOWN 处理。文件描述符的读取异常通过 Android 流传递。

| 观察 | 首先检查 | 恢复动作 |
|---|---|---|
| 未发现插件、协议已停用 | 包名、签名、authority、权限、版本交集、启用开关 | 从本地管理页检查和启用，按需激活。无需连接相机即可管理 |
| 协议未响应、权限异常 | 非空 extras、宿主权限、冷启动拦截、进程存活 | 用户发起激活后重试连接。禁止绕过签名 |
| GX85 等待确认、701 | 机身弹窗、回放模式、热点是否仍在 | 机身允许，必要时回放后刷新 |
| ez Share 设备响应超时、设备连接失败、目录响应无效 | Wi-Fi 路由、地址、XML、游标、会话 | 切到正确 Wi-Fi，重连后从根目录开始。当前插件将多种异常映射成同一提示 |
| 打开失败或管道提前结束 | 检查令牌、代际、variant 大小写、服务绑定和实际字节数 | 中止发布并清理临时输出，重列目录后重试 |
| 有缩略图却无法导入 | 检查是否只有 PREVIEW、无有效原件、已全部导入 | 查看确认页缺失与已存计数，不把预览升级成原件 |
| 预览后再次请求设备 | 检查 fullPreview、原件长度、身份、缓存淘汰及进程重启 | 只在完整同代 JPG 命中时复用。RAW 的内嵌图不能满足原件导入 |
| 相机断开 | 检查当前网络和原会话网络是否一致 | “重新连接”进入 Wi-Fi 设置或重建会话，“直接断开”释放相册，进行中的导入先结束 |

ez Share 的连接超时 5 秒，读取超时 20 秒。服务绑定成功发起后等待回调最多 5 秒，BoundTransfer 的批量 read 每约 1.5 秒检查一次，连续无数据约 25 秒时报错。上述时间分别属于连接、读取和进程间传输，不是整个批次的超时。
