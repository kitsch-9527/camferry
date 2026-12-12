# 统一插件接口验证

2026-12-12，未发布的 API 1 工作区，Debug 构建。基座和插件应一起重建安装。当前协议要求插件清单提供机型、名称与地址类型，连接结果提供 identityScope。已移除旧桥接、旧授权字段和预发布任务记录读取器。旧安装中的设置和未完成任务不迁移，已发布到手机的照片不会被主动删除。

## 结果与边界

| 验证 | 执行数 | 结果 |
|---|---:|---|
| camera-core | 38 | 通过 |
| app JVM | 44 | 通过 |
| transfer-provider 两个构建变体 | 2 | 通过，同一时间解析用例分别运行 |
| Android 8.0 API 26 浅色 | 9 + 2 | 传输及界面流程通过 |
| Android 14 API 34 深色 | 9 + 2 | 传输及界面流程通过 |

[应用单例与传输测试](../app/src/androidTest/java/com/kitsch/gx85sync/TransferTest.kt)检查应用容器、会话管理器、下载队列及缓存是否复用同一实例，核对内置插件清单，回放相机目录并读取文件，比较保存前后的 SHA-256。网络用例使用虚拟机本地 MockWebServer、录制的 GX85 响应和合成数据。真机结果另列。

[会话单元测试](../app/src/test/java/com/kitsch/gx85sync/SessionManagerTest.kt)覆盖并发连接、过期断开请求、传输保护、网络校验失败、取消后清理和最小能力插件。[分页测试](../camera-core/src/test/kotlin/camferry/MediaRepositoryTest.kt)覆盖目录与照片混排、分页重叠、异常游标和预览排序。

[界面测试](../app/src/androidTest/java/com/kitsch/gx85sync/VisualFlowTest.kt)通过演示插件检查目录、预览、缩放、选片、导入、本地相册、设置、日志及更新导航。视觉自动化使用只读启动的虚拟机，测试后关闭。

## OPPO Find N2 实机回归

Android API 36，隔离应用 ID 使用 live 后缀，避免覆盖原应用和 QA 安装。只读取相机和卡上的文件，导入样片到手机。两种热点均通过手机系统设置连接。

| 来源 | 实测结果 |
|---|---|
| GX85 | 相册 158 张，分页、预览、总数探测、授权、重新连接通过。JPG 3,734,528 字节、RW2 19,601,920 字节，均经复读 SHA-256 比对，重复入队未新增任务 |
| ez Share | 根目录 16 个文件夹。ARW 14,647,296 字节，首次读取失败后自动重试完成，复读 SHA-256 一致，重复提交和重连通过 |

实测中 ColorOS 限制首次后台启动插件。经授权入口启动插件后，连接成功。基座自动检测也统一经此入口。GX85 第一次复读大文件超时，前台重新校验通过。ez Share 的混合目录触发预览大小排序异常，单元测试复现后将缺省值改为 Long，复测相同目录首屏正常加载 30 张照片。混合目录复测中 JPG 4,227,072 字节、ARW 14,876,672 字节均完成导入及 SHA-256 比对。再次提交未重复入队。手机相册按来源和格式筛选分别显示 ez Share 的 1 个 JPG 和 2 个 RAW。共核对 5 个源文件。

ez Share 1.5 在实测后转为正式插件。手机插件管理实测显示「ezShare · 构建 5」及「Sony α7S · 实验 · 构建 4」，内置 APK 与独立 APK 逐字节一致。正式标记变更后，实机插件清单测试通过。此后 Sony α7S 一代在固件 3.20 上通过[真机 JPG 导入验证](sony-transfer.md)，于 2026-12-13 转为正式插件 1.5（构建 5）。未覆盖断电换卡、所有固件、第三方分享接收端或长时间整卡压力测试。

[实机测试](../app/src/androidTest/java/com/kitsch/gx85sync/LiveDeviceTest.kt)须显式传入 camera 参数，值为插件包名后缀。folder 可选，指定根目录下的目录名。每次最多选取一个 JPG 和一个 RAW 写入手机。该用例不应在无授权的用户设备上运行。

## 升级验证

Android 14 只读虚拟机通过安装、基座升级恢复任务、插件升级、卸载和重新安装 5 个阶段。版本 9 和 10 使用同一工作区的协议及日志格式，分别搭配构建号 1 和 2 的插件，验证覆盖安装和数据保留。未验证跨旧协议迁移。

## 复现

在项目根目录执行下列命令。Android 测试需要同签名插件和独立虚拟机，运行时会写入演示照片并修改测试设置。

```sh
./gradlew :camera-core:test :app:testDebugUnitTest \
  :transfer-provider:testSonyDebugUnitTest :transfer-provider:testEzshareDebugUnitTest \
  :app:assembleDebug :app:assembleDebugAndroidTest \
  :demo-provider:assembleDebug :gx85-provider:assembleDebug :transfer-provider:assembleDebug
```

API 26 可用 [传输脚本](../scripts/test-protocols.sh)安装并运行。API 34 直接通过 adb install -r 安装上述 Debug APK，包括演示插件和测试 APK。在测试虚拟机上授予通知权限，API 26 则需授予读写外部存储权限。替换下列 SERIAL，分别执行两组测试。浅色模式将 dark 改为 false。

```sh
adb -s SERIAL shell am instrument -w -e class com.kitsch.gx85sync.TransferTest \
  com.kitsch.gx85sync.test/androidx.test.runner.AndroidJUnitRunner
adb -s SERIAL shell am instrument -w -e dark true -e class com.kitsch.gx85sync.VisualFlowTest \
  com.kitsch.gx85sync.test/androidx.test.runner.AndroidJUnitRunner
```
