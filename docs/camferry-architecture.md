# CamFerry · 系统架构与运行机制

[项目手册](project-guide.md) · [M1 验收](m1-verification.md) · 2026-12-12 · 构建 10 · Android 8.0 起 · 插件 API 1

CamFerry 负责把相机里的照片经 Wi-Fi 导入手机。底座统一处理选片、任务恢复、通知、存储和版本管理。每个协议 APK 负责解释相机响应。当前实机覆盖 Panasonic DMC-GX85 固件 1.30。

## 模块与运行边界

```mermaid
flowchart LR
    UI[底座 app] --> M[ComponentManager]
    M --> G[GitHub 目录和 Releases]
    UI --> B[CameraBridge]
    UI --> P[ProviderAdapter]
    B -->|IPC| X[gx85-provider]
    X --> L[lumix]
    L --> C[相机]
    P -->|IPC| D[Sony、ezShare 或 demo]
    UI --> Q[DownloadRepository]
    Q -->|通用资源| P
    Q --> J[ImportJournal]
    Q --> W[MediaStore 或文档树]
    Q -->|GX85 原件| B
    B -->|NetworkOriginal| C
    W --> R[LocalGalleryRepository]
    R --> A[离线相册]
```

| 设计问题 | 实现与阅读入口 |
| --- | --- |
| 如何标识同一张照片的多个原件、重试和去重 | [数据模型与恢复](data-model.md) · [camera-core](../camera-core/src/main/kotlin/camferry) |
| 如何实现协议、安装与更新 | [插件基座契约](host.md) · [最小示例](../examples/provider) |
| 为什么 GX85 有单独的下载路径 | [GX85 插件](../plugins/gx85) · [LUMIX 协议](lumix.md) · [后台下载实测](gx85-notifications-2026-12-12.md) |
| 如何评估新设备 | [ezShare 模型评估](ezshare-compatibility.md) · [Sony 与平台规划](platform.md) |
| 产品与官网如何演进 | [产品设计](app-redesign.md) · [早期提案与发布设想](https://github.com/kitsch-9527/camferry/blob/cd6bbfe/docs/camferry-architecture.md) |

生产 app 依赖 camera-core，lumix 仅供 app 测试使用。GX85 插件单独依赖 lumix，提供相机握手、回放、DLNA 分页和资源解析。首页提供协议选择入口。GX85 的专用相册通过 CameraBridge 保留页码、预览和批量准备。Sony、ezShare 通过 ProviderAdapter 进入通用目录。三者统一提供 Session，下载队列按会话准备任务并按资源键读取。详见[协议验证与限制](protocol-validation.md)。

## 进程、依赖与状态所有权

[Gradle 模块表](../settings.gradle.kts)定义编译边界。一个模块可以输出多个 APK。运行时由 Android 包管理器发现组件，底座不动态加载协议代码。

| 层 | 入口 | 持有的状态与边界 |
| --- | --- | --- |
| 界面 | [AppNav](../app/src/main/java/com/kitsch/gx85sync/ui/AppNav.kt)、Compose 与 ViewModel | 连接页、协议管理、远程相册、本地相册、设置和日志。界面生命周期不决定已发布文件的生命周期 |
| 进程内协调 | [AppContainer](../app/src/main/java/com/kitsch/gx85sync/core/AppContainer.kt) | 用应用上下文组装设置、网络、相机会话、下载和图库。进程退出后内存状态消失 |
| 领域契约 | [camera-core](../camera-core/src/main/kotlin/camferry) | 纯 Kotlin 类型、资源键、兼容性决策、导入日志和增量检查点，可用 JVM 测试 |
| Android 适配 | [platform](../app/src/main/java/com/kitsch/gx85sync/platform) | 查询包、验证身份、发起 IPC、将插件响应适配为领域模型，处理 GX85 原件网络读取 |
| 独立 APK | [gx85](../plugins/gx85)、[transfer](../plugins/transfer)、[demo](../examples/provider) | 各自持有会话与设备协议状态。transfer 的 Sony 与 ezShare 变体分别安装和更新 |
| 持久化 | [data](../app/src/main/java/com/kitsch/gx85sync/data) | 配置、恢复记录、临时输出和已发布文件各自管理。图库从存储重建 |
| 分发 | [工作流](../.github/workflows)、[目录](../catalog/index.json)、[官网](../site) | GitHub 托管构建和分发。相机连接及已下载照片的浏览不经过发布服务器 |

## 连接与会话

1. ComponentManager 查询声明 `dev.camferry.CAMERA_PROVIDER` 的 Provider，检查签名、权限、包名和版本。插件元数据提供机型、显示名、地址类型和默认地址。
2. SettingsStore 按插件包名和稳定机型 ID 读取覆盖值。插件升级不能因为显示名变更而丢失设置。当前每个 APK 声明一种机型，同型号多台机身没有独立的用户配置入口。
3. GX85 进入专用握手和相册，通用插件经 ContentResolver 调用 connect、list、close，通过 openAssetFile 返回只读文件描述符。插件通讯细节与示例见[API 1](host.md)。
4. [Session](../camera-core/src/main/kotlin/camferry/Camera.kt) 暴露来源、会话 ID、身份可信范围、目录分页、批量准备和资源流。游标绑定会话与目录。换机后必须重新枚举，不能把前一会话的令牌传给新插件。
5. 释放连接时需要考虑仍在读取的任务。AppContainer 提供等待队列空闲再关闭会话的路径。进程退出后，恢复依赖持久化身份与重新连接。

**已知耦合。** GX85 的界面、连接桥和原件读取仍有底座专用逻辑。新协议优先复用通用目录与文件描述符接口。若需要新的浏览能力，先给领域契约添加可选能力及降级行为，再评估是否提升插件 API。

## 一次导入如何完成

```mermaid
sequenceDiagram
    participant U as 远程相册
    participant Q as 下载服务与队列
    participant J as ImportJournal
    participant S as Session
    participant W as 手机存储
    participant G as 本地相册
    U->>Q: 按所选格式提交资源
    Q->>J: 保存待处理记录
    Q->>S: prepare 和 open
    S-->>Q: Transfer 流和可用长度
    Q->>W: 写入未发布输出
    alt 文件头及已知长度通过校验
        Q->>W: 发布文件
        Q->>J: 完成任务并清理记录
        Q-->>G: 通知重新扫描
        G->>W: 读取已发布文件并分组
    else 读取或校验失败
        Q->>Q: 按来源与失败类型决定重试
    end
```

[下载服务](../app/src/main/java/com/kitsch/gx85sync/service/DownloadService.kt)负责前台通知、进度和完成入口，返回 START_NOT_STICKY。进程被杀后不能依赖系统自动重启服务。[下载仓库](../app/src/main/java/com/kitsch/gx85sync/data/DownloadRepository.kt)协调任务、会话和写入。只进入内存队列而未写入日志的任务没有恢复保证。重连时按身份证据决定能否继续，通用读取从文件开头重试。

Android 8、9 使用隐藏临时文件，Android 10 起通过 MediaStore 待发布状态隔离写入中的文件。用户指定文档树时依赖目录提供方和持久授权。不同存储路径的失败清理和恢复条件见[数据模型](data-model.md)。

## 四种身份不能混用

| 问题 | 标识与用途 | 易错点 |
| --- | --- | --- |
| 读取哪套地址 | ConnectionProfile 使用包名和机型 ID | 不按显示名称、IP 或版本号分区 |
| 当前连接能做什么 | Session 的 sessionId、Source 和 IdentityScope | 设备身份可靠不代表能识别换卡。SESSION 范围不得跨连接复用 |
| 重试哪份文件 | ResourceKey 包含协议、设备、介质、目录、对象、代际、变体 | 缩略图、原件、转换件及交付件需区分。临时 URL 不适合作持久键 |
| 离线按什么筛选 | PhotoOrigin 使用插件和机型，写入 CF1 文件名 | 来源筛选不能充当同一机身或同一存储卡的证明 |

例如 GX85 一组选中 JPG 和 RW2，产生两项可独立重试的任务，使用相同媒体分组标识。另一插件即使给出相同对象编号，也不能与这一组合并。资源键摘要用于识别资源，下载包的 SHA-256 用于校验安装包，两者用途不同。

## 离线相册为何不依赖插件

[LocalGalleryRepository](../app/src/main/java/com/kitsch/gx85sync/data/LocalGalleryRepository.kt) 在 IO 线程扫描可访问的保存位置。API 26–28 枚举旧系统保存目录，API 29 起查询 MediaStore 图片与下载集合；配置了 RAW 目录时还扫描相应文档树。文件名中的 `CF1~插件后缀~机型ID~摘要.扩展名` 提供来源，扫描过程无需查询已安装插件。

[GalleryViewModel](../app/src/main/java/com/kitsch/gx85sync/ui/gallery/GalleryViewModel.kt)与[显示层](../app/src/main/java/com/kitsch/gx85sync/ui/gallery/GalleryScreen.kt)按来源和格式筛选、计算组数及文件数，使用筛选后的集合浏览。发布过程中合并刷新请求，任务结束及回到页面时重新核对。列表按需绘制，扫描仍需枚举相册。大图库的扫描成本和文档树访问延迟需要单独测量。

回归时应在**卸载后且尚未重装**的条件下断网、杀进程、重新打开相册，核对来源、总数、首尾预览和文件内容。此时再安装插件会掩盖对插件注册表的错误依赖。[M1 测试记录](m1-verification.md)包含该场景。

## 更新、信任与数据兼容

[组件管理器](../app/src/main/java/com/kitsch/gx85sync/platform/ComponentManager.kt)管理目录缓存、下载和系统安装入口。[Inventory.plan](../camera-core/src/main/kotlin/camferry/Updates.kt)根据本机清单计算操作。自动检查受开关和检查间隔控制，用户也可手动刷新。安装仍需用户在系统界面确认。

| 阶段 | 约束 |
| --- | --- |
| 获取目录 | 按仓库、通道、底座构建号区分缓存。QA 目录 9 提供插件 1，目录 10 提供插件 2 |
| 版本决策 | 分别检查 Android minSdk、组件版本、插件所需最低底座和接口范围。已启用插件与候选底座冲突时阻止升级 |
| 暂存 | 网络下载要求 HTTPS。安装包写入私有缓存，限制 256 MiB。远程包比对目录摘要和元数据，本地包没有远程摘要可比对。两条路径都验证签名 |
| 安装 | 再次读取清单和传输状态，检查安装来源授权，通过 FileProvider 临时授予读取权。失败的暂存会清理，底座自更新后仍可能残留缓存 |
| 升级后 | 重新查询已安装插件与可用版本。停用偏好和检查开关需在进程替换前完成写盘。升级不应清空照片和机型配置 |

以模拟首发构建 9 为持久化起点，构建 10 能读取 CFJB v1 与 v2，新增资源摘要。设置命名空间、文件名和任务日志是三项独立契约。后续变更应保留旧读取器或显式迁移，提交升级前写入、升级后恢复及重复执行的验证样例。未知日志版本目前跳过，不能据此承诺降级兼容。当前无需迁移上线前原型数据。

## 贡献、验证与分发

1. 贡献者先交型号、固件、脱敏响应、资源映射与支持范围。相同协议优先扩展现有插件，新握手或目录模型可从 demo-provider 起步。用[模拟相机](../examples/gx85/README.md)验证通用流程，再用实体机验证厂商差异。
2. [PR 检查](../.github/workflows/check.yml)执行核心和 app 单测、app 和三种相机插件的 Lint、五个 Debug APK 构建及 Android 8 虚拟机回归，上传保留七天的测试产物。实际设备、换卡、锁屏和固件兼容性需要另附证据。
3. [升级演练](../.github/workflows/qa.yml)手动生成配套测试版本。按[验收步骤](host.md)验证安装、新协议发现、升级、停用、删除和恢复。正式目录[当前为空](../catalog/index.json)，QA 签名和测试包仅限同轮演练。
4. [Pages 工作流](../.github/workflows/pages.yml)负责官网部署。正式发布前需建立持续可用的发布签名、版本目录生成与回退验证。建议逐项记录 JPG、RAW、断线恢复和已知限制。

## 后续设计与验收条件

| 优先项 | 设计方向 | 验收条件 |
| --- | --- | --- |
| 统一相册入口 | 按插件能力选择目录浏览、页码或游标、预览与原件读取。普通插件保留文件描述符路径 | 首页可切换 demo 和 GX85，切换后旧会话失效，历史相册仍可访问 |
| 跨卡身份 | 在来源范围基础上增加介质证据和版本化记录，验证首发后索引兼容性 | 两张卡同名同号不误跳过，升级后仍能恢复旧任务 |
| 新协议 | 实卡核验 ezShare 两类接口，Sony α7S 核验服务发现、可交付格式和授权过程 | 真机证据区分预览、转换件和原件，未验证能力不列为支持 |
| 增量同步 | 在可靠来源上接入检查点与候选任务的原子提交 | 崩溃重启不漏项，游标过期可重新枚举，源变化不复用检查点 |

AIDL、独立签名根、自动增量同步和完整诊断导出属于[目标架构](platform.md)。当前插件开发以 API 1 的 ContentProvider 契约为准。
