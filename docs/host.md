# CamFerry 插件基座 · API 1 接入与验收

2026-12-12 · [架构总览](camferry-architecture.md) · [数据模型](data-model.md) · [通用客户端](../app/src/main/java/com/kitsch/gx85sync/platform/ProviderAdapter.kt)

应用与 GX85、ez Share、Sony α7S 插件均计划以 **1.0.0** [首次正式发布](release-1.0.0.md)。本文参考开发基座  0.4.2（构建 11），接口版本仍为 API 1。开发时请先读[完整调用手册](plugin-api-v1.md)和[插件实现规范](plugin-implementation.md)。

## 模块边界

camera-core 在 JVM 上独立运行。app 负责发现和验证插件、打开会话、处理传输、检查长度和文件头，再通过 Android 公开照片。lumix 独立编译，在 GX85 插件中处理握手和浏览协议。外部插件通过 Android ContentProvider 调用和文件描述符接入。v1 选择该系统接口以复用 Android 的权限检查和流式读取，平台设计中 AIDL、独立签名根、自动后台同步属于后续扩展。

[ComponentManager](../app/src/main/java/com/kitsch/gx85sync/platform/ComponentManager.kt) 查询 `dev.camferry.CAMERA_PROVIDER`。插件与底座必须使用相同签名，Provider 已启用、导出，并以 `${host}.permission.CAMERA_PLUGIN` 同时保护读写。应用元数据 camferry.minApi 和 camferry.maxApi 声明接口范围，camferry.minHost 声明最低底座构建号。Android minSdk 独立判断。参考 [GX85 清单](../plugins/gx85/src/main/AndroidManifest.xml)。

## 机型声明和连接设置

插件在 application 声明 camferry.model（稳定机型标识）、camferry.label（显示名）、camferry.defaultAddress 和 camferry.addressKind。IPV4 仅允许纯 IPv4，HTTP 支持设备地址与端口，DESCRIPTION 另允许设备描述路径，NONE 隐藏地址设置。禁止保存带账号、查询或片段的地址。示例见 [GX85 清单](../plugins/gx85/src/main/AndroidManifest.xml)和[传输插件的构建配置](../plugins/transfer/build.gradle.kts)。

每个已安装协议在管理页有独立的连接设置。连接时查询已验签插件并读取对应设置。当前每个 APK 声明一个机型，后续同一协议族有多个机型时需增加机型清单和选择入口。机型 ID 不随显示名或语言变化。

## 添加协议

复制 examples/provider，修改命名空间、包名、Provider 与模块注册。包名为 dev.camferry.plugin. 加小写字母开头的标识符，允许数字与下划线。authority 等于包名。保留清单中的 action、signature 权限和接口版本元数据。call 必须显式检查调用方权限。实现者自行维护会话并在读取时验证身份，超时和 close 时释放连接。

| 方法 | 输入 | 输出 |
| --- | --- | --- |
| connect | address 与 api | result 字符串中的 JSON 包含 session、device、storage、identityScope，设备与介质键由插件生成 |
| list | session、folder、cursor、limit，根目录为空串 | folders、items 与可选 next。每页总项数不超过 limit。参考示例的中文特殊字符目录 |
| openAssetFile | 只读 asset URI，携带 session、folder、id、generation、variant | Android AssetFileDescriptor，文件只含请求的资源 |
| close | session | 空 JSON 对象。客户端只发送一次，旧令牌可能被拒绝 |

资源键独立于分组、缩略图和短期 URL。身份不确定时使用会话范围键，避免跨设备错误去重。基座构建 11 支持 PHOTO 下的 ORIGINAL（JPG、RW2 或 ARW）及用户明确选择的 CONVERTED、DELIVERED（仅 JPG）。源格式、转换结果和未知种类单独建模。SyncJournal 提供检查点与候选项原子提交、重复发现去重、重启读取和发布确认。现有手动相册还没有调度增量发现；外部读取使用零偏移。接入真实增量和范围读取时，需验证卡端时间、代际和返回范围。

### 通用消息与失败处理

底座调用 `ContentResolver.call(base, method, null, extras)`，base 为 content:// 加插件包名。extras 是 Bundle。成功返回 Bundle 的 result 字符串，内容为 JSON 对象。失败返回 error 字符串。相机响应缺字段或插件无响应时终止该次请求。插件应在连接失效时拒绝旧令牌。客户端 close 只发送一次，插件仍应容忍重复释放资源。

通用目录还可返回 modifiedAt 和 firstPhotoAt，媒体可返回 deviceFingerprint 和 fullPreview。条件与示例见[调用手册](plugin-api-v1.md#ipc)。

以下是最小示例，设备名和标识符均为示意。connect 传 address 字符串和整数 api=1，取得会话。

```json
{"session":"s1","device":"demo-body","storage":"card-a","identityScope":"STABLE"}
```

list 传 session=s1、folder 空串、cursor 空值和整数 limit=20。limit 范围为 1 至 200，folders 与 items 合计不得超限。下例省略 next 表示末页。

```json
{
  "folders": [],
  "items": [{
    "title": "IMG_0001",
    "kind": "PHOTO",
    "assets": [
      {"id":"1","generation":"g1","variant":"thumb","role":"PREVIEW","format":"JPG"},
      {"id":"1","generation":"g1","variant":"JPG","role":"ORIGINAL","format":"JPG"}
    ]
  }]
}
```

items 映射到 Page.media。可选 capturedAt 映射为 capturedAtMillis。asset 的 id 和 format 分别映射为 objectId 和 deliveredFormat，可选 sourceFormat、size。未知 kind 回退 UNKNOWN，未知 role 会导致解析失败。新增必需角色前需要升级接口版本。通用路径只读零偏移，URI 各参数分别编码。

```text
content://dev.camferry.plugin.demo/asset?session=s1&folder=&id=1&generation=g1&variant=JPG
```

## 构建 11 支持的可选扩展

- connect 必须声明 identityScope 为 STABLE、DEVICE_ONLY 或 SESSION。设备与存储身份均可靠时才选 STABLE。
- capabilities 包含 BOUND_TRANSFER 时，插件应声明受同一签名权限保护的 dev.camferry.TRANSFER 服务，底座在文件描述符有效期间绑定它。没有该能力的插件仍用普通 AssetFileDescriptor。
- DELIVERED 表示可导入、来源未核实的相机交付件。发出此角色的插件必须声明 minHost 至少为 8。详见[模型](data-model.md)与[虚拟机回归](protocol-validation.md)。
- 底座按会话调用 prepare(keys)，默认校验来源。GX85 在此预解析 URL。单个或整页导入都通过 Session.open(key, 0)，传输结束后释放绑定和流。

## 本地验证

从同一台开发机编译主程序与示例。安装 Debug 主程序，在设置中选择本地示例 APK，确认 Android 安装，然后连接 demo，打开测试相册，导入 JPG。对比 examples/gx85/sample.jpg 的 SHA-256。运行以下命令创建更新包，再次选择本地 APK 即可测试协议升级。

```sh
./gradlew :demo-provider:assembleDebug -PdemoVersion=2
```

正式版与 Debug 证书相互独立。GitHub Actions 的测试 APK 仅用于该次构建的配套测试。宿主升级要沿用正式证书并增加 versionCode。发布前运行单测和 Lint，对照设备固件逐项记录连接、翻页、原件导入、断线和重试。

## GitHub 版本目录

[版本决策](../camera-core/src/main/kotlin/camferry/Updates.kt) 先排除系统过低、低版本和同版本，再检查传输忙碌状态。升级底座时，任一启用插件与候选底座不兼容都会阻止升级。安装或更新协议时，先满足 minHost，再检查双方 API 范围有交集。停用保留安装包，删除交给系统卸载。发现新插件和更新提示由目录与已安装清单比对产生。

目录下载的 APK 需要匹配 SHA-256、底座签名及完整 Component 元数据，再交由系统确认安装。QA 渠道从对应 Release 读取 `catalog-<底座构建号>.json`，生成规则见 [qa_catalog.py](../.github/qa_catalog.py)。

默认源 kitsch-9527/camferry 的 main 分支 catalog/index.json。应用启动时默认自动检查，成功后 24 小时内复用目录，手动检查可跳过缓存。连接所选相机 Wi-Fi 时暂停联网检查，断开后在前台空闲时恢复。首页红点汇总主程序和已安装插件的可用更新。升级主程序后会比较内置插件版本，可从应用更新页离线升级。每个版本的提示关闭后保留红点，安装仍需系统确认。下载前显示包名和版本，安装前重新检查设备状态。失败保留旧版，允许重新选择安装包。GitHub 目录决定可见版本，安装信任来自宿主 APK 证书。以下仅展示字段，摘要须替换为实际文件的 64 位小写十六进制 SHA-256。

```json
{
  "schema": 1,
  "components": [{
    "package": "dev.camferry.plugin.demo",
    "versionCode": 2,
    "minSdk": 26,
    "minApi": 1,
    "maxApi": 1,
    "minHost": 4,
    "asset": "demo-v2/demo.apk",
    "sha256": "<sha256>"
  }]
}
```

每个包在目录内只有一项。asset 由 GitHub Release 标签与文件名组成。主程序包名 com.kitsch.gx85sync，minHost 为 1。协议目录不接收任意外部下载地址。测试包不应写入正式目录。

### 冷启动与真机验收

部分 ColorOS 设备会阻止首次通过 ContentProvider 拉起从未启动过的协议。插件可提供声明 dev.camferry.ACTIVATE 和 android.intent.category.DEFAULT 的 Activity，使用与 Provider 相同的签名权限。底座仅在用户点击连接后向指定插件发起请求。入口准备好后返回 RESULT_OK 并退出，底座再发起 connect。取消时不连接。未声明入口的插件继续直接访问 Provider。参见 examples/provider 的 ActivateActivity。

在 GitHub Actions 手动执行 Android upgrade rehearsal。每次运行生成独立测试证书，同一轮验收只能使用同一预发布标签中的文件。请在测试设备按下列顺序验证。

1. 安装 host-9，确认首页同时显示应用更新和新协议。先从应用内安装 demo-1。另用 gx85-1 和 gx85-2 重复升级验收，连接相机前核对底座版本至少为 6。
2. 升级 host-10，重启后核对 demo 仍为 1，确认出现协议更新。
3. 更新 demo-2，核对系统包版本和管理页一致。停用后重启并确认仍停用。
4. 启用后首次连接，打开测试相册，核对样例照片。下载后与 examples/provider/src/main/res/raw/sample.jpg 的 SHA-256 比较。
5. 断开并删除协议，确认系统中包已移除，首页再次提示发现协议。恢复测试前的安装来源权限。

在断网或下载失败后核对旧组件仍可用。记录系统版本、流水线编号、失败步骤和重试结果。测试机使用独立 QA 底座，勿卸载用户正式包。

## GX85 适配器

plugins/gx85 生成独立 APK，最低底座构建 6。app 的生产运行时不包含 lumix 模块。底座保留相册界面、历史相册目录和格式设置。插件完成网络绑定、相机授权、回放切换、DLNA 分页、缩略图旋转与原片读取。首次启动被系统限制时，点首页「检测相机」并允许打开插件。

### 会话与网络

手机先加入相机 Wi-Fi。底座按 IPv4 路由识别相机网络，允许 Wi-Fi 为非默认网络。插件在自身进程绑定相机网络。底座对原件请求单独指定该网络的 socketFactory，GitHub 请求继续走默认网络。此流程无需定位和附近设备权限。

连接可能需要机身确认。SOAP 701 时尝试切换回放再重试。界面可见、已连接且空闲时约每 15 秒探测一次，传输期间跳过，手动断开停止自动探测。探测不能保证机身一直不休眠。

### GX85 扩展与原件传输

[插件端](../plugins/gx85/src/main/java/dev/camferry/plugin/gx85/GxProvider.kt) 提供 probe 读取 total，list 用从 1 开始的数字页码，支持已知 total，返回 page、pages、total 和每行 id、generation。通用插件无需实现这些扩展。

```mermaid
sequenceDiagram
    participant H as 底座下载队列
    participant P as GX85 插件
    participant C as 相机 Wi-Fi
    H->>H: 前台服务登记任务
    loop 已选的不同原件
        H->>P: original(session, id, generation, variant)
        P-->>H: url, agent, lengthHeader, dateHeader
    end
    loop 依次传输
        H->>C: 使用当前相机网络请求原件
        C-->>H: 长度、时间和字节流
        H->>H: 校验、发布、清除成功任务
    end
```

声明 DIRECT_HTTP 的会话由 [ProviderAdapter](../app/src/main/java/com/kitsch/gx85sync/platform/ProviderAdapter.kt) 在队列启动前准备原件，按资源键在会话内保存直读参数。未获得计划时读取 /asset，关闭时释放缓存。BOUND_TRANSFER 可单独声明。

[NetworkOriginal](../app/src/main/java/com/kitsch/gx85sync/platform/NetworkOriginal.kt) 核对当前相机 IP，拒绝带用户信息的地址，禁用代理与重定向，读取超时 20 秒。长度优先取 X-FILE_SIZE，再取响应体长度。拍摄时间读取 X-REC_DATE_TIME。会话失效时需重新连接，任务仅保留资源身份。

### 通知与恢复

Android 13 起首次主动导入时请求通知权限。拒绝后仍可导入，通知栏进度可能不可见。DownloadService 使用 dataSync 前台服务，静默通知 1001 展示当前文件、剩余项和进度，约每 500 毫秒限频更新。已知长度显示百分比和 MiB，未知长度显示已接收量。队列结束后撤销进度通知、发布批次结果 1002 并停止服务。无需唤醒锁或电池白名单。

[实机验证](gx85-notifications-2026-12-12.md)覆盖 OPPO API 36 亮屏切到系统相册，4 个文件共 48,792,064 字节，约 30.6 秒，逐项 SHA-256 一致。长时间熄屏、强制停止和其他厂商系统仍待验证。

noBackupFilesDir/imports 保存按资源键区分的任务。GX85 只能确认机身身份，重连后清理旧会话未发布的临时输出和任务，需重新选择照片。同一张照片跨连接再次导入可能产生副本。自定义文档目录需保留原授权。

app/src/test/resources/gx85 来自 DMC-GX85 固件 1.30。device.xml 替换设备名、序列号和 UDN。701.xml、play.xml、first.xml 和 last.xml 为实际响应，规范化行尾。两页请求的起始项与数量分别为 148/10、0/8。未保存私人图像。执行 ./gradlew :camera-core:test :app:testDebugUnitTest 可离线回放。
