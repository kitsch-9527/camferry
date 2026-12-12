# 影渡相机插件实现规范

应用与 GX85、ez Share、Sony α7S 插件均计划以 **1.0.0** [首次正式发布](release-1.0.0.md)。各包独立维护整数构建号，插件接口仍为 API 1。

当前实现参考开发基座 **0.4.2，versionCode 11，插件 API 1**。字段和请求样例见 [API 调用手册](plugin-api-v1.md)。本文用“必须”标记本项目的接入要求，用“建议”标记工程建议，用“当前实现”标明构建 11 的行为。每项要求是否自动校验，以所链接代码为准。

## 1. 从哪个模块开始

| 要完成的工作 | 首选位置 | 应保持的边界 |
|---|---|---|
| 新增普通相机、Wi-Fi 卡或文件夹协议 | 从 [demo-provider](../examples/provider) 起步，对照 [transfer](../plugins/transfer) | 插件识别设备、列目录、声明资源、解析私有协议并输出字节 |
| 修改 GX85 的发现、授权、DIDL 或预览 | [gx85](../plugins/gx85) 和 [lumix](../lumix) | 保持 GX85 的既有 variant、页码和原件解析语义 |
| 新增通用媒体信息或格式 | [camera-core](../camera-core/src/main/kotlin/camferry/Camera.kt) 和 [格式策略](../camera-core/src/main/kotlin/com/kitsch/gx85sync/protocol/DownloadFileType.kt) | 同步评估解析、缓存、导入、文件校验、离线解码、兼容性 |
| 修改交互、缓存预算、任务、存储或权限 | [app](../app/src/main/java/com/kitsch/gx85sync) | 保持多插件行为一致，不在界面解析相机 XML、URL 或文件名规则 |

所有插件共用 ProviderAdapter。实现 connect、list、/asset 和 close 即可完成浏览和导入。会话可声明增强能力，详见[能力声明](plugin-api-v1.md#capabilities)。

## 2. 创建模块和声明组件

1. 复制示例到新目录，在 [settings.gradle.kts](../settings.gradle.kts) 注册模块。演示包使用内置样本，接真机时替换其会话、目录和资源读取逻辑。
2. 在模块的 Gradle 配置中设置唯一 applicationId、namespace、versionCode 和 minSdk。正式包采用 `dev.camferry.plugin.<后缀>`。后缀用 `[a-z][a-z0-9_]{0,63}`，兼容文件名生成规则。现有两套插件 minSdk=26。versionCode 为正数，更新时递增。
3. 在 application 上声明下表字段。插件 API、Android SDK、基座 versionCode 各自独立。新增插件只验证过当前基座时，建议 minHost 填 11。验证过旧版后再降低。
4. 声明受保护的 Provider。需要冷启动激活或绑定时，再增加 Activity 和 Service。参考 [GX85 清单](../plugins/gx85/src/main/AndroidManifest.xml) 和 [ez Share 清单](../plugins/transfer/src/main/AndroidManifest.xml)。
5. 运行时安装的插件无需写入基座路由表。若要随基座分发，再配置 [app 的插件打包任务](../app/build.gradle.kts) 和内置安装入口，检查每个构建变体使用对应的 APK。

| application 元数据 | 类型 | 取值规则 |
|---|---|---|
| camferry.minApi / camferry.maxApi | Int | 当前均填 1，必须为有效正区间且与基座有交集 |
| camferry.minHost | Int | 最低基座 versionCode，缺省为 1。使用 DELIVERED 至少为 8 |
| camferry.model | String | 稳定机型 ID，`[A-Za-z0-9_-]{1,64}`。更改会影响设置、文件名和离线来源 |
| camferry.label | String | 供用户查看，可本地化 |
| camferry.defaultAddress | String | 默认设备地址，必须能通过对应地址类型的 normalize 检查 |
| camferry.addressKind | String | IPV4、HTTP、DESCRIPTION、NONE，大小写必须匹配 |

[ConnectionProfile](../camera-core/src/main/kotlin/camferry/ConnectionProfile.kt) 使用 `camera/<plugin>/<model>/` 作为机型命名空间。IPV4 仅接受规范点分十进制。HTTP 允许纯地址或 http 前缀和可选端口，不允许非根路径。DESCRIPTION 可带描述路径。NONE 不使用网络地址。非空网络地址不得含凭据、查询、片段或域名。端口范围 1–65535。基座拒绝缺少机型、显示名或地址类型的插件。

### Manifest 示例

以下使用 Gradle 占位符 `${applicationId}` 和 `${host}`。正式宿主为 `com.kitsch.gx85sync`，QA 通道为 `com.kitsch.gx85sync.qa`。Gradle 须给 host 赋值，类名用实际 namespace。若不提供绑定或激活能力，去掉对应组件并同步调整连接响应。

```xml
<manifest xmlns:android="http://schemas.android.com/apk/res/android">
  <uses-permission android:name="android.permission.INTERNET"/>
  <uses-permission android:name="android.permission.ACCESS_NETWORK_STATE"/>
  <application android:allowBackup="false" android:usesCleartextTraffic="true">
    <meta-data android:name="camferry.minApi" android:value="1"/>
    <meta-data android:name="camferry.maxApi" android:value="1"/>
    <meta-data android:name="camferry.minHost" android:value="11"/>
    <meta-data android:name="camferry.model" android:value="CardA"/>
    <meta-data android:name="camferry.label" android:value="Card A"/>
    <meta-data android:name="camferry.defaultAddress" android:value="192.168.4.1"/>
    <meta-data android:name="camferry.addressKind" android:value="HTTP"/>
    <provider android:name=".CardProvider" android:authorities="${applicationId}"
              android:exported="true" android:permission="${host}.permission.CAMERA_PLUGIN">
      <intent-filter><action android:name="dev.camferry.CAMERA_PROVIDER"/></intent-filter>
    </provider>
    <activity android:name=".ActivateActivity" android:exported="true"
              android:permission="${host}.permission.CAMERA_PLUGIN">
      <intent-filter>
        <action android:name="dev.camferry.ACTIVATE"/>
        <category android:name="android.intent.category.DEFAULT"/>
      </intent-filter>
    </activity>
    <service android:name=".TransferService" android:exported="true"
             android:permission="${host}.permission.CAMERA_PLUGIN">
      <intent-filter><action android:name="dev.camferry.TRANSFER"/></intent-filter>
    </service>
  </application>
</manifest>
```

- 插件与宿主必须用同一签名。当前基座比较单一签名，检查 Provider 已启用、导出、authority 等于包名、读写权限均为宿主的 signature 权限。插件在 call 入口仍须显式验证调用权限。不要为调试移除访问控制。
- 接入明文局域网设备时才允许相应 HTTP 访问。只有像 GX85 一样需要绑定进程网络时才额外申请 CHANGE_NETWORK_STATE。相机插件不负责写用户相册，无需为导入自行申请照片库写入权限。
- 激活 Activity 只确认进程启动并退出。绑定服务提供 Binder 维持传输期间进程存活，流仍通过 Provider 传递。参照 [ActivateActivity](../plugins/transfer/src/main/java/dev/camferry/plugin/transfer/ActivateActivity.kt) 和 [TransferService](../plugins/common/kotlin/dev/camferry/provider/TransferService.kt)。

## 3. 会话与 Provider 实现顺序

| 阶段 | 必须满足 | 失败时 |
|---|---|---|
| onCreate | 仅完成轻量初始化。插件管理、选择和配置可离线使用 | 不在启动时等待设备或远程目录 |
| connect | 校验调用方、api 和地址。选择目标 Wi-Fi，验证设备协议，生成不可预测的非空令牌，给出准确身份范围 | 释放本次连接资源。GX85 先释放旧连接，ez Share 在新连接成功后替换旧连接，调用方不可依赖失败后旧令牌仍有效 |
| list | 核对令牌、目录、游标和 limit。返回有界的 folders 与 items，登记当前会话可读资源 | 拒绝错误输入，不得把错误页伪装成“没有照片” |
| openFile 或 openAssetFile | 只允许 r、/asset 和已登记资源。校验会话、目录、对象、版本、变体。先返回读端，再从工作线程向写端复制 | 读取失败通过可靠管道报告，不能吞掉异常并返回正常 EOF |
| close | 只处理当前令牌，释放资源表、客户端、连接池和网络绑定 | 清理函数可重复执行，旧令牌不得影响新会话 |

**线程与取消**。控制面可用同步块串行更新活动会话。打开时在锁内解析不可变请求，实际 socket 读取和管道写入在锁外完成，避免一个慢文件阻塞其他控制调用。当前 GX85 的预览和原件各有一个单线程执行器，ez Share 使用两个工作线程。基座按可见位置安排缩略图，插件不要另起整页并发预取。读端被关闭时停止对应写入，所有异常路径都要释放响应和文件描述符。

**网络与输入**。使用当前设备 Wi-Fi 的 socketFactory 或独立插件进程绑定。对设备回传的资源 URL 再校验 scheme、host、用户名和密码。限制响应体、解析深度和重定向，禁用外部实体，拒绝跨主机地址。日志仅保留阶段、状态码、大小和耗时，不记录会话令牌、原始 MAC、完整资源 URL、私密文件路径或照片内容。这里是新插件的要求，不能从某个旧插件的宽松检查推导出通用许可。

## 4. 资源身份、代际和去重

### 4.1 选择身份范围

| 设备证据 | identityScope | 当前行为 |
|---|---|---|
| 能识别设备和存储介质 | STABLE | source 保持原值，可持久匹配 |
| 只能识别机身 | DEVICE_ONLY | 保留机身标识，storage 使用会话摘要。重连后重新选片，避免换卡同号误跳过 |
| 无可靠介质标识或仅有临时目录 | SESSION | 基座将 storage 替换为以 session: 开头的会话派生摘要，旧令牌不能用于新会话 |

`ResourceKey` 的字段依次为 `source.adapter, source.device, source.storage, folder, objectId, generation, variant`。每个字段按 Kotlin 字符串长度、冒号、原值拼接，UTF-8 后取 SHA-256 小写十六进制。直接复用 `digest()`，避免分隔符、字符长度和大小写差异。

- `mediaId()` 将 variant 替换成 `media` 再计算摘要，用于相册分组。不要让两个不同原件对象共享同一逻辑 ID，也不要把一次性的签名 URL 当作 ID。
- Asset.importId() 使用媒体摘要。若设备指纹有效且 size 为正，计算前用指纹替换 storage。指纹只用于去重。
- 当前 ez Share client 从规范化的设备 MAC 派生指纹，排除重复单一字符和默认占位地址，只对 createTime、fileSize 为正的行附带。不要把主机 IP 或 SSID 视为介质证明。新插件若无法证明身份，应省略指纹。
- generation 必须对同一文件稳定，内容被替换时应变化。优先使用设备提供的版本、原始修改记录和长度。不要使用当前手机时间、列表位置或显示格式化后的日期。
- 同一照片不同格式共用媒体摘要，扩展名区分格式。任务日志按完整资源键区分变体。

### 4.2 一张照片如何声明多个资源

以下是通用插件的合成示例，展示同一照片的 JPG、RAW 和预览。ez Share 实卡通常把两种扩展名作为不同对象返回，不应强行合并。若同一条有多个相同交付格式的资源，通用相册优先 ORIGINAL，其次比较长度。避免无意义的重复候选。

```json
{
  "title":"IMG_0042","kind":"PHOTO","fullPreview":"jpeg-large",
  "assets":[
    {"id":"42","generation":"v7","variant":"thumb","role":"PREVIEW","format":"JPG"},
    {"id":"42","generation":"v7","variant":"jpeg-large","role":"PREVIEW","format":"JPG","size":4200000},
    {"id":"42","generation":"v7","variant":"jpg","role":"ORIGINAL","format":"JPG","size":4200000},
    {"id":"42","generation":"v7","variant":"arw","role":"ORIGINAL","format":"ARW","size":14800000}
  ]
}
```

通用相册先按 previewRank 升序排列预览，再比较 size，两者缺省为 0。排序相同时按返回顺序，小图在前。没有原件时仍可展示 PREVIEW。

## 5. 预览、缓存与导入

### 5.1 让基座复用完整 JPG

[OriginalPreviewCache](../app/src/main/java/com/kitsch/gx85sync/platform/OriginalPreviewCache.kt) 只接受明确声明的完整预览。必须同时满足以下条件。

1. fullPreview 精确命中唯一一个 PREVIEW、JPG 资源。
2. 同条有唯一匹配的 ORIGINAL、JPG，mediaId 相同，size 相等且大于零。
3. 插件确认二者是逐字节相同的完整文件。当前基座依据声明和元数据判断，不能证明两份等长内容天然相同。
4. 基座打开预览时可以直接请求原件 variant。插件必须支持用这个 variant 打开完整原件。缩小、重新编码、旋转后重写的图、RAW 内嵌 JPEG 和转换件均不能声明此别名。

[PhotoDiskCache](../app/src/main/java/com/kitsch/gx85sync/platform/PhotoDiskCache.kt) 的策略属于当前实现，插件不得依赖某项必定命中。

| 项目 | 构建 11 的策略 |
|---|---|
| 生命周期 | 每个基座进程使用独立 run 目录。AppContainer 在 IO 协程清除旧目录，首次访问无需等待。切到 Wi-Fi 设置再回来且进程仍在时继续使用 |
| 容量 | 上限为 512 MiB、可用空间的 10%、保留 512 MiB 后剩余量中的最小值，最低为 0。约 2,048 个文件，按最近访问时间淘汰 |
| 单文件 | 已知长度超过 128 MiB 或预算不足走远端。未知长度预留 16 MiB，实际超过该值则该次缓存写入报错 |
| 写入 | 使用 64 KiB 缓冲、临时 .part、长度与 JPEG 头校验，再改名为 .photo。普通原件直接导入未命中时无需先填满缓存 |
| 内存 | Coil 内存缓存上限为 48 MiB 与最大堆的 1/8 中较小者。SessionPreview 对文件流直接读取，非文件流的预览缓冲上限为 32 MiB |
| 清理 | 设置页清理照片缓存及内存图像，不删除已导入的文件和记录。旧进程缓存无法作为长期离线照片使用 |

所有生产会话共用预览缓存。仅在插件声明预览与原件完全一致并且大小匹配时复用原件。缓存命中不代表已经发布到相册。

### 5.2 用户选择与任务提交

[PhotoChoices 和 ImportPlan](../app/src/main/java/com/kitsch/gx85sync/ui/PhotoLibrary.kt) 按照片 ID 记忆格式。选择前或选择后改变当前张的格式，都只影响当前照片。只存在一种格式时，逐张模式采用现有格式。多选确认默认使用逐张选择。明确选择统一格式后，缺失的格式跳过，不用其他类型补位。取消确认不会改写逐张选择。

| 例子 | 应进入队列 |
|---|---|
| A 选 JPG，B 选 RAW，C 选双格式 | A.JPG、B 的 RAW、C.JPG 和 C 的 RAW |
| A 已有 JPG，B 已有 RAW，两者都选双格式 | A 的 RAW 和 B.JPG |
| 仅 JPG 的 A 与仅 RAW 的 B，统一 RAW | 仅 B 的 RAW，计一次缺失 |
| 全部已存或只有预览 | 无待保存任务，确认按钮不可执行 |

[FolderAlbum](../app/src/main/java/com/kitsch/gx85sync/ui/album/FolderAlbum.kt) 只将 pendingFiles 中选择的格式还原为 Asset 并调用 enqueueAssets。

### 5.3 原件完整性与恢复

[DownloadRepository](../app/src/main/java/com/kitsch/gx85sync/data/DownloadRepository.kt) 管理任务、临时输出、取消和发布。[ImportJournal](../camera-core/src/main/kotlin/camferry/ImportJournal.kt) 记录导入工作。插件输出原始字节，不自行写 MediaStore 或 SAF。

- 已知的目录长度与传输报告长度都必须等于实际写入字节数。缺少任一项时仍校验其余项。未知长度用 null，禁止伪造。大小相同不代表内容哈希相同。
- 当前 JPG 最少 1,000 字节，头为 `FF D8 FF`。RW2 最少 10,000 字节，头为 `49 49 55 00`。ARW 最少 10,000 字节，头为 `49 49 2A 00`。文件头只是基本检查，仍须验证实际可解码预览。
- 插件若使用 HTTP 范围读取，要核对 206、起止偏移、完整长度和同一代际。服务器返回 200 时不得把全量内容追加到部分文件。API 1 的通用 open 只接受 offset=0。
- JPG 默认保存到 Pictures/GX85Sync，RAW 可选择文档树。验证失败不得发布残缺文件。测试进程重启、换卡和切换插件时，确保过期日志不触发错源读取。

## 6. 版本、打包与发布

- 新增可选字段须给出缺省行为，并验证声明和不声明两种情况。新增强制字段、角色或不兼容语义时先设计 API 版本协商。只改变本插件的私有设备协议时通常无需调整通用 API。
- 用 [Inventory](../camera-core/src/main/kotlin/camferry/Updates.kt) 检查 minSdk、版本升降、传输忙碌、minHost 和 API 交集。基座更新不能使仍启用的插件变得不兼容。
- 本地安装检查 APK 描述和签名。远程发布还要匹配目录元数据及 SHA-256，单包上限 256 MiB。稳定目录见 [catalog/index.json](../catalog/index.json)，schema=1，components 中每个 package 只能出现一次。asset 采用单层 `发布标签/文件.apk`，不得含双点。notes 可省略。
- 以下为结构示例。全零摘要仅占位，发布前必须替换为实际文件 SHA-256。不要把示例写进正式目录。

```json
{"schema":1,"components":[{
  "package":"dev.camferry.plugin.carda","versionCode":1,"minSdk":26,
  "minApi":1,"maxApi":1,"minHost":11,"asset":"carda-1/carda.apk",
  "sha256":"0000000000000000000000000000000000000000000000000000000000000000",
  "notes":"首次支持 Card A"
}]}
```

在仓库根目录按需构建。开发包、正式包和 QA 包分别使用匹配的宿主、权限和证书。不要把测试签名当作正式升级签名。

```sh
./gradlew :demo-provider:assembleDebug :gx85-provider:assembleDebug :transfer-provider:assembleEzshareDebug
./gradlew :camera-core:test :app:testDebugUnitTest :transfer-provider:testEzshareDebugUnitTest
python3 scripts/release.py build 1.0.0
shasum -a 256 plugins/gx85/build/outputs/apk/release/gx85-provider-release.apk
shasum -a 256 plugins/transfer/build/outputs/apk/ezshare/release/transfer-provider-ezshare-release.apk
```

## 7. 提交前验收清单

以下是新插件的验收计划。实测范围另见 [逐张选择与真机记录](photo-selection-tests.md)。

| 检查项 | 操作 | 通过标准 |
|---|---|---|
| 离线管理 | 关闭相机，打开插件管理、选择、改地址、启停，再主动同步 | 本地功能不等待相机响应，远程失败可见且不覆盖本地设置 |
| 安装与升级 | 检查错误签名、低版本、超出 API 区间、传输中更新 | 拒绝不合条件的包并解释原因 |
| 连接 | 冷启动、授权等待、用户拒绝、错误地址、换热点、重连 | 状态随网络更新，旧令牌失效，断开后可重新选择 |
| 分页 | 空目录、恰好一整页、多页、过滤后空页、非法 cursor、跨目录游标 | 不丢项、不重复、游标可终止，目录时间有可信来源 |
| 文件 | 仅 JPG、仅 RAW、同一对象双格式、不同对象同名主干、仅预览 | 角色和格式准确，未知类型不冒充原件 |
| 浏览 | 快速切图、反向切图、放大、横滑缩略条、列表和宫格切换 | 无串图，方向正确，按位置加载，选中和已存状态不串张 |
| 完整性 | 断流、错误长度、错误文件头、HTML 错误页、范围错位、无权限、存储不足 | 不发布损坏文件，错误可诊断，允许后续重试 |
| 缓存 | 原图预览再导入、缩略图再导入、换代、清理、进程重启 | 仅完整同代 JPG 复用，首个新请求不等待旧缓存删除 |
| 导入与恢复 | 混选、改选、取消、部分已存、重复提交、进程被杀、重新打开 | 实际文件列表与确认一致，已导入可离线查看，旧会话不可错用 |
| 回归 | 覆盖平铺和文件夹两种相册 | 验证最小接口与可选直传、会话切换和异常重试 |

建议把脱敏协议样本、错误响应、测试代码和实测结论一起提交。新增格式时同时覆核 [PhotoSelectionTest](../app/src/test/java/com/kitsch/gx85sync/PhotoSelectionTest.kt)、[缓存测试](../app/src/test/java/com/kitsch/gx85sync/OriginalPreviewCacheTest.kt) 和 [卡时间测试](../plugins/transfer/src/test/java/dev/camferry/plugin/transfer/CardTimeTest.kt)。
