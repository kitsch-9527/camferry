# CamFerry 0.2 · 接入与测试

## 模块边界

camera-core 在 JVM 上独立运行。app 负责发现和验证插件、打开会话、处理传输、检查长度和文件头，再通过 Android 公开照片。lumix 独立编译，保留 GX85 的专用浏览体验。外部插件通过 Android ContentProvider 调用和文件描述符接入。v1 选择该系统接口以复用 Android 的权限检查和流式读取，平台设计中 AIDL、独立签名根、自动后台同步属于后续扩展。

## 添加协议

复制 examples/provider，修改命名空间、包名、Provider 与模块注册。包名为 dev.camferry.plugin. 加小写字母开头的标识符，允许数字与下划线。authority 等于包名。保留清单中的 action、signature 权限和接口版本元数据。call 必须显式检查调用方权限。实现者自行维护会话并在读取时验证身份，超时和 close 时释放连接。

| 方法 | 输入 | 输出 |
| --- | --- | --- |
| connect | address 与 api | result 字符串中的 JSON 包含 session、device、storage，设备与介质键由插件生成 |
| list | session、folder、cursor、limit，根目录为空串 | folders、items 与可选 next。每页总项数不超过 limit。参考示例的中文特殊字符目录 |
| openAssetFile | 只读 asset URI，携带 session、folder、id、generation、variant | Android AssetFileDescriptor，文件只含请求的资源 |
| close | session | 空 JSON 对象，允许重复关闭 |

资源键独立于分组、缩略图和短期 URL。身份不确定时使用会话范围键，避免跨设备错误去重。v1 导入 PHOTO 下的 ORIGINAL，交付格式为 JPG 或 RW2。源格式、转换结果和未知种类单独建模。SyncJournal 提供检查点与候选项原子提交、重复发现去重、重启读取和发布确认。现有手动相册还没有调度增量发现；外部读取使用零偏移。接入真实增量和范围读取时，需验证卡端时间、代际和返回范围。

## 本地验证

从同一台开发机编译主程序与示例。安装 Debug 主程序，在设置中选择本地示例 APK，确认 Android 安装，然后连接 demo，打开测试相册，导入 JPG。对比 examples/gx85/sample.jpg 的 SHA-256。运行以下命令创建更新包，再次选择本地 APK 即可测试协议升级。

```sh
./gradlew :demo-provider:assembleDebug -PdemoVersion=2
```

正式版与 Debug 证书相互独立。GitHub Actions 的测试 APK 仅用于该次构建的配套测试。宿主升级要沿用正式证书并增加 versionCode。发布前运行单测和 Lint，对照设备固件逐项记录连接、翻页、原件导入、断线和重试。

## GitHub 版本目录

默认源 kitsch-9527/camferry 的 main 分支 catalog/index.json。用户可手动刷新，或开启进入协议中心时每日一次的检查。下载前显示包名和版本，安装前重新检查设备状态。失败保留旧版，允许重新选择安装包。GitHub 目录决定可见版本，安装信任来自宿主 APK 证书。以下仅展示字段，摘要须替换为实际文件的 64 位小写十六进制 SHA-256。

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
