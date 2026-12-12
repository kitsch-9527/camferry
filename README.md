# CamFerry · 相机摆渡

Android 8.0 起可用的 Wi-Fi 照片导入工具。延续 GX85 Sync 的应用 ID 和存储目录。已验证的相机为 Panasonic DMC-GX85（固件 1.30）。Sony α7S 与 ezShare 已有实验插件，仅通过[模拟协议验证](docs/protocol-validation.md)，尚待实体设备验证。

[M1 升级与离线相册验收报告](docs/m1-verification.md) · [构建 8 阶段说明（2026-12-12）](docs/status-2026-12-12.md) · [下一阶段计划与验收标准](docs/next-phase.md)

## 文档导航

- [项目手册](docs/project-guide.md)覆盖设备选择、安装、同步、相册、权限和常见问题。
- [系统架构](docs/camferry-architecture.md)说明模块依赖、会话、数据流、离线相册与发布边界。
- [插件开发](docs/host.md)与[数据模型](docs/data-model.md)提供接口样例和持久化契约。

## 使用

先安装与底座同一批构建的相机协议 APK，或在「设置 → 应用与协议」中下载安装。相机热点通常不能访问互联网，请提前安装。

在相机开启 Wi-Fi 并用手机加入热点。点击「检测相机」，按提示在机身确认授权，进入相册选择 JPG、RW2 或两者，点击「同步选中」。系统相册路径为 Pictures/GX85Sync，RAW 也可以单独选择目录。

「设置 → 应用与协议」提供 GitHub 版本检查、本地 APK 检查、协议启停和外部协议连接。外部协议包与宿主需使用同一签名。测试构建请使用同一次 Actions 中的底座和所需插件。稳定版目录只列出已发布组件。

## 开发

使用 JDK 17、Android SDK 36 和 Gradle Wrapper。在项目根运行：

```sh
./gradlew :camera-core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug :demo-provider:assembleDebug :gx85-provider:assembleDebug :transfer-provider:assembleDebug
```

| 模块 | 职责 |
| --- | --- |
| camera-core | Kotlin 领域契约、组件兼容判断、增量同步日志与单元测试 |
| transfer-provider | sony 和 ezshare 两个独立 APK，共用受限 HTTP、只读资源管道和会话管理 |
| gx85-provider | 可单独安装、更新和卸载的 GX85 插件，独立网络和会话管理 |
| lumix | 插件使用的 SSDP、cam.cgi、DLNA、DIDL 和原件读取 |
| app | Android 主程序、权限、下载队列、图库、协议中心 |
| examples/provider | 可独立安装的示例协议，使用合成照片 |
| examples/gx85 | [模拟相机](examples/gx85/README.md) |
| catalog | GitHub 组件目录 |
| site | 官网预览 |

参阅[架构总览](docs/camferry-architecture.md)、[数据模型与导入恢复](docs/data-model.md)、[插件接入与更新](docs/host.md)、[GX85 协议说明](docs/lumix.md)、[ezShare 评估](docs/ezshare-compatibility.md)。[平台规划](docs/platform.md)包含后续目标，已实现的功能以接入文档为准。
