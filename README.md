# 影渡 · CamFerry

[官方网站](https://kitsch-9527.github.io/camferry/) · [下载 Android 1.0.4](https://github.com/kitsch-9527/camferry/releases/tag/v1.0.4) · [☕ 请我喝杯咖啡](#support)

Android 8.0 起可用的 Wi-Fi 照片导入工具。1.0.0 已在 Panasonic GX85、Sony α7S 一代和 ez Share 实体卡上完成导入与离线查看测试。[实机验收记录](docs/release-device-check.md) · [官网插件使用说明](https://kitsch-9527.github.io/camferry/#plugins)

## 应用截图

OPPO Find N2 上的影渡 1.0.0 候选版。点击截图可查看原图。

| 首页 · 连接相机 | 插件管理 · 选用设备 |
| --- | --- |
| <a href="site/images/screenshots/connect.png"><img src="site/images/screenshots/connect.png" width="260" alt="影渡首页的连接相机、选择插件和插件管理入口"></a> | <a href="site/images/screenshots/plugins.png"><img src="site/images/screenshots/plugins.png" width="260" alt="插件管理页列出当前使用的 GX85 及可选用的 ez Share 和 Sony 插件"></a> |

[M1 升级与离线相册验收报告](docs/m1-verification.md) · [构建 8 阶段说明（2026-12-12）](docs/status-2026-12-12.md) · [下一阶段计划与验收标准](docs/next-phase.md)

## 文档导航

- [项目手册](docs/project-guide.md)覆盖设备选择、安装、同步、相册、权限和常见问题。
- [系统架构](docs/camferry-architecture.md)说明模块依赖、会话、数据流、离线相册与发布边界。
- [基座 API 1 调用手册](docs/plugin-api-v1.md)覆盖构建 11 的通用接口、可选直传能力和 ez Share 卡协议。
- [插件实现规范](docs/plugin-implementation.md)说明接入、身份、缓存、原件传输、发布和回归验收。
- [插件开发](docs/host.md)与[数据模型](docs/data-model.md)提供接口样例和持久化契约。

## 使用

[Sony α7S 安装与配对指南](docs/install-sony.md) · [机内应用 0.4.2](https://github.com/kitsch-9527/camferry/releases/tag/camera-v0.4.2) · [手机插件 SonyCam 1.0.0](https://github.com/kitsch-9527/camferry/releases/tag/sonycam-v1.0.0)

影渡 1.0.4 支持边导入边浏览。使用 Sony α7S 机内同步导入 ARW 原件时，请先在手机上联网同步 SonyCam，再用电脑安装机内应用。

使用内置插件时，先安装影渡主程序，再从首页「插件管理 → 可离线安装」安装对应机型。首次授权后返回影渡，点「继续安装」，在系统界面确认。

手机连上设备热点，在「已安装插件」中选用对应机型，点「连接」。选片后在确认页核对格式和文件数。照片默认保存至 Pictures/GX85Sync，也可以单独指定 RAW 目录。断开设备后，从「已导入」查看手机中的照片。

## 开发

[自动签名和发布](docs/release-automation.md)说明 GitHub Actions、候选包、正式更新及签名存储。

应用更新和插件目录共用编译时固定的 GitHub 仓库，设置页只读。默认使用 `kitsch-9527/camferry`。在 GitHub Actions 仓库变量中设置 `UPDATE_REPOSITORY`（格式为 `owner/repo`）可覆盖后续构建。本地可用 `./gradlew :app:assembleDebug -PupdateRepository=owner/repo`，命令行参数优先。更改来源不会迁移目录或发布文件，目标仓库需提供相应的目录和安装包。

使用 JDK 17、Android SDK 37 和 Gradle Wrapper。在项目根运行：

```sh
# 自动构建并内置当前源码的 GX85、Sony α7S 和 ezShare 插件，不包含演示插件
python3 scripts/release.py build 1.0.0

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

<a id="support"></a>
## ☕ 请我喝杯咖啡

如果影渡让你的摄影生活更方便，欢迎请我喝杯咖啡。

你的支持将用于持续开发和更多相机的适配。

<p align="center">
  <a href="site/images/wechat-qr.png"><img src="site/images/wechat-qr.png" width="220" alt="微信赞赏码，点击查看原图"></a><br>
  微信扫码赞赏，或保存图片后用微信「扫一扫」从相册识别。
</p>
