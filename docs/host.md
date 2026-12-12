# CamFerry 0.3 · 接入与测试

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

### 冷启动与真机验收

部分 ColorOS 设备会阻止首次通过 ContentProvider 拉起从未启动过的协议。插件可提供声明 dev.camferry.ACTIVATE 和 android.intent.category.DEFAULT 的 Activity，使用与 Provider 相同的签名权限。底座仅在用户点击连接后向指定插件发起请求。入口准备好后返回 RESULT_OK 并退出，底座再发起 connect。取消时不连接。未声明入口的插件继续直接访问 Provider。参见 examples/provider 的 ActivateActivity。

在 GitHub Actions 手动执行 Android upgrade rehearsal。每次运行生成独立测试证书，同一轮验收只能使用同一预发布标签中的文件。请在测试设备按下列顺序验证。

1. 安装 host-6，确认首页同时显示应用更新和新协议。先从应用内安装 demo-1。
2. 升级 host-7，重启后核对 demo 仍为 1，确认出现协议更新。
3. 更新 demo-2，核对系统包版本和管理页一致。停用后重启并确认仍停用。
4. 启用后首次连接，打开测试相册，核对样例照片。下载后与 examples/provider/src/main/res/raw/sample.jpg 的 SHA-256 比较。
5. 断开并删除协议，确认系统中包已移除，首页再次提示发现协议。恢复测试前的安装来源权限。

在断网或下载失败后核对旧组件仍可用。记录系统版本、流水线编号、失败步骤和重试结果。测试机使用独立 QA 底座，勿卸载用户正式包。

## GX85 适配器

plugins/gx85 生成独立 APK，最低底座构建 6。app 的生产运行时不包含 lumix 模块。底座保留相册界面、历史相册目录和格式设置。插件完成网络绑定、相机授权、回放切换、DLNA 分页、缩略图旋转与原片读取。首次启动被系统限制时，点首页「检测相机」并允许打开插件。

分页扩展使用 probe 获取数量，list 支持数字页码与可选已知总数。原片通过 Android 可靠管道流式传递，发送侧核对相机声明的字节数。底座空闲时每 15 秒探测，传输期间跳过。手动断开停止自动探测。该机制不改变机身电源设置。

noBackupFilesDir/imports 保存按资源键区分的任务。重连同一来源后重新读取相机目录并从头下载中断的原片，处理已登记的部分文件，不承诺字节级续传。机身未提供可靠的存储卡序列号，换卡且文件编号相同时仍可能冲突。自定义文档目录需保留原授权。

app/src/test/resources/gx85 来自 DMC-GX85 固件 1.30。device.xml 替换设备名、序列号和 UDN。701.xml、play.xml、first.xml 和 last.xml 为实际响应，规范化行尾。两页请求的起始项与数量分别为 148/10、0/8。未保存私人图像。执行 ./gradlew :camera-core:test :app:testDebugUnitTest 可离线回放。
