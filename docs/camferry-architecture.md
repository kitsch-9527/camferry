# CamFerry · 架构与设计索引

2026-12-12 · Android 8.0 起 · 插件 API 1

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
    Q --> J[ImportJournal]
    Q --> W[MediaStore 或文档树]
    Q -->|GX85 原件| B
    B -->|NetworkOriginal| C
```

| 设计问题 | 实现与阅读入口 |
| --- | --- |
| 如何标识同一张照片的多个原件、重试和去重 | [数据模型与恢复](data-model.md) · [camera-core](../camera-core/src/main/kotlin/camferry) |
| 如何实现协议、安装与更新 | [插件基座契约](host.md) · [最小示例](../examples/provider) |
| 为什么 GX85 有单独的下载路径 | [GX85 插件](../plugins/gx85) · [LUMIX 协议](lumix.md) · [后台下载实测](gx85-notifications-2026-12-12.md) |
| 如何评估新设备 | [ezShare 模型评估](ezshare-compatibility.md) · [Sony 与平台规划](platform.md) |
| 产品与官网如何演进 | [产品设计](app-redesign.md) · [早期提案与发布设想](https://github.com/kitsch-9527/camferry/blob/cd6bbfe/docs/camferry-architecture.md) |

生产 app 依赖 camera-core，lumix 仅供 app 测试使用。GX85 插件单独依赖 lumix，提供相机握手、回放、DLNA 分页和资源解析。首页提供协议选择入口。GX85 的专用相册通过 CameraBridge 保留页码、预览和批量准备。Sony、ezShare 通过 ProviderAdapter 进入通用目录。三者统一提供 Session，下载队列按会话准备任务并按资源键读取。详见[协议验证与限制](protocol-validation.md)。

## 贡献、验证与分发

1. 贡献者先交型号、固件、脱敏响应、资源映射与支持范围。相同协议优先扩展现有插件，新握手或目录模型可从 demo-provider 起步。用[模拟相机](../examples/gx85/README.md)验证通用流程，再用实体机验证厂商差异。
2. [PR 检查](../.github/workflows/check.yml)执行核心和 app 单测、app 和三种相机插件的 Lint、五个 Debug APK 构建及 Android 8 虚拟机回归，上传保留七天的测试产物。实际设备、换卡、锁屏和固件兼容性需要另附证据。
3. [升级演练](../.github/workflows/qa.yml)手动生成配套测试版本。按[验收步骤](host.md)验证安装、新协议发现、升级、停用、删除和恢复。正式目录[当前为空](../catalog/index.json)，QA 签名和测试包仅限同轮演练。
4. [Pages 工作流](../.github/workflows/pages.yml)负责官网部署。正式发布前需建立持续可用的发布签名、版本目录生成与回退验证。建议逐项记录 JPG、RAW、断线恢复和已知限制。

## 后续设计与验收条件

| 优先项 | 设计方向 | 验收条件 |
| --- | --- | --- |
| 统一相册入口 | 按插件能力选择目录浏览、页码或游标、预览与原件读取。普通插件保留文件描述符路径 | 首页可切换 demo 和 GX85，切换后旧会话失效，历史相册仍可访问 |
| 跨卡身份 | 在来源范围基础上增加介质证据和版本化记录，迁移旧下载索引 | 两张卡同名同号不误跳过，升级后仍能恢复旧任务 |
| 新协议 | 实卡核验 ezShare 两类接口，Sony α7S 核验服务发现、可交付格式和授权过程 | 真机证据区分预览、转换件和原件，未验证能力不列为支持 |
| 增量同步 | 在可靠来源上接入检查点与候选任务的原子提交 | 崩溃重启不漏项，游标过期可重新枚举，源变化不复用检查点 |

AIDL、独立签名根、自动增量同步和完整诊断导出属于[目标架构](platform.md)。当前插件开发以 API 1 的 ContentProvider 契约为准。
