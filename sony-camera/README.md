# CamFerry for Sony ILCE-7S

[下载、覆盖升级与 USB 安装指南](../docs/install-sony.md)

## 机内应用界面

| 等待连接 · 按中心键查看网络详情 | 传输中 · 保持手机连接相机热点 |
| --- | --- |
| ![机身显示 DIRECT 热点、密码与访问码](../site/images/screenshots/sony-camera-pair.png) | ![机身显示原件发送进度及已发送文件数](../site/images/screenshots/sony-camera-transfer.png) |

图为 0.4.2 模拟器截图，使用示例数据。请以自己相机屏幕上的 Wi-Fi 密码和六位访问码为准。

## 首次配对与日常连接

1. 相机打开 CamFerry 0.4.2。手机连接机身显示的 DIRECT Wi-Fi，无互联网时保持连接。中心键可显示网络名称、密码和地址。
2. 打开影渡，选择「CamFerry · Sony 机内同步」，点「已连接，查找相机」。首次核对两端的八位机身编号，输入六位访问码。Wi-Fi 密码用于加入热点，访问码用于配对。
3. 下次打开机内应用并连接同一热点，在影渡查找相机即可。手机按机内应用生成的完整 UUID 保存每台机身的凭据。同型号机身可分别配对，一次连接一个热点。清除机内应用数据或重装会改变编号。图库中的历史文件名仍由主程序按插件及型号显示。
4. 添加第二部手机时，先让第一部手机退出传输、断开相机 Wi-Fi。相机亮屏后按一次 Fn，第二部手机加入相机热点，在影渡中输入新访问码。相机会保留第一部手机的配对。以后轮换只需切换 Wi-Fi 和查找相机。配对期间再次按 Fn 可取消添加。
5. 机身左右键浏览已配对手机。核对手机连接时提示的六位编号，按两次下键移除选定手机，中心键取消。移除最后一部手机后重新显示访问码。MENU 退出同步。

0.4.2 支持原图传输与缩略图分段读取并行。最多同时读取两个文件，额外的文件请求返回 503，手机稍后可重试。状态查询和配对仍可处理。缩略图的分段请求不计入原图进度。

0.4.1 在顶部显示电量，机身未提供数据时显示 --%。已配对时，手机加入热点约 5 秒后关闭后屏和 EVF 输出，传输继续。首次配对或添加手机时保留访问码，配对完成后再计时。熄屏后第一次按键仅唤醒，约 10 秒无操作再次熄屏。退出请在亮屏时按 MENU。断开连接自动亮屏。固件不支持关闭显示输出时退回黑画面和低亮度。未连接时空闲 30 秒调暗。

三分钟没有按键、手机加入或有效传输时退出并关闭热点，恢复相机正常自动关机策略。传输按数据写出进度重置超时。实际亮度及休眠行为取决于机身固件。

应用使用旧版 Android 存储权限，只读 DCIM 下的 ARW、JPG 和 JPEG。目录在启动时生成，请勿在传输中换卡。预览使用范围读取，下载保留原件。只拍 RAW 时不会自动生成独立 JPG。仅在可信相机直连网络使用，首次配对密钥和原件由 HTTP 传输，没有额外 TLS 加密。

## 手机插件

在影渡「插件管理 → 同步插件」安装 SonyCam，或选择本地 `sonycam-1.0.0.apk`（`dev.camferry.plugin.sonycam`），与原 `dev.camferry.plugin.sony` 共存。要边导入边浏览，请将影渡更新到 1.0.4。新插件在独立 Gradle 模块 `:sonycam-provider` 中构建，复用目录和预览读取代码，签名必须与主程序相同，通过[独立插件流程](../docs/release-automation.md)发布。调试测试先执行 `./gradlew :sonycam-provider:assembleDebug :app:assembleDebug :app:assembleDebugAndroidTest`，再在专用 API 26 模拟器上执行 `bash scripts/test-protocols.sh emulator-5554`。

## 开发与安装

在本目录执行 `bash build.sh`。使用 JDK 17 或 21、Android SDK 34、Build Tools 35.0.0 和开发机现有的 Android debug 签名。生成 `build/CamFerry-Camera.apk`，仅用于相机。更新同包名应用须沿用相同签名。在 MTP 模式下用 [Sony-PMCA-RE](https://github.com/ma1co/Sony-PMCA-RE) 的 install 功能安装。机身端不需要开启调试、修改固件或获取 root。

协议参考 [Recipe Lab](https://github.com/voxivoid/recipe-lab-sony-pmca/blob/main/docs/DEVELOPMENT.md#transfer-to-phone) 和 [OpenMemories Framework](https://github.com/ma1co/OpenMemories-Framework)。多手机配对使用 CamFerry 0.4.0 和 SonyCam 0.3.0。旧版六位码 URL 已停用。

- `GET /api/hello` 返回协议标识、机身 UUID、本次会话随机数及配对状态。
- 首次配对时手机在请求头提交访问码，相机返回随机密钥。每次启动通过 HMAC-SHA256 派生会话路径，旧路径不能跨会话使用。
- `GET /<session>/api/status` 返回读卡状态。`GET /<session>/api/files` 返回目录。`GET /<session>/files/DCIM/<目录>/<文件>` 只匹配当前快照中的文件，支持单段 Range。

中文界面使用 Noto Sans SC 字体子集，许可见 assets/OFL.txt。新增文字时需重新生成字形子集。

## 2026-12-13 实机记录

ILCE-7S 固件 3.20，机内 Android 2.3.7，CamFerry 0.2。OPPO Find N2 使用正式版影渡 1.0.0 和独立插件 sonycam 0.1.0。相机 Direct 热点下列出 185 项，94 ARW 和 91 JPG。选两项混合导入，任务页显示已保存 2 / 2，文件位于 Pictures/GX85Sync。

| 文件 | 字节 | SHA-256 比对基准 | 结果 |
| --- | ---: | --- | --- |
| _DSC4069.ARW | 12,779,520 | 同卡 USB 直读 | 一致 |
| P1730775.JPG | 2,800,128 | 独立 HTTP 复读 | 一致 |

JPG 来自卡内松下目录，未测试索尼同次拍摄的 RAW+JPG 对。原 Sony α7S 插件和主程序的 APK 在安装新插件前后 SHA-256 相同。仅在本机安装验证，未对外发布。

## 多手机回归测试

在本目录执行 `bash build.sh`、`javac -cp build/classes -d build/test test/CardTest.java` 和 `java -cp build/classes:build/test dev.camferry.camera.CardTest`。本地测试使用两份独立凭据交替读取同一份原件，验证重启后凭据保留、旧会话失效、单独移除和旧版单手机记录迁移。未实测两部实体手机同时连接热点。

## 2026-12-15 正式签名包回归

OPPO Find N2 上影渡 1.0.0 覆盖升级为 1.0.3，保留 SonyCam 0.4.0（构建 4）和原 Sony 插件。连接 ILCE-7S 的 DIRECT 热点后沿用已有配对，列出 185 项。相机 Wi-Fi 下在线目录暂停同步。跨日期选择两个文件，任务显示已保存 2 / 2，手机保存文件的 SHA-256 与 12 月 13 日同名测试原件的历史副本分别一致。

| 文件 | 字节 | SHA-256 |
| --- | ---: | --- |
| _DSC4069.ARW | 12779520 | `764e3bf4fa1536df92e911c9bb5f5f700413eb84afeca1fb6c44e346b3dd2d74` |
| P1730775.JPG | 2800128 | `00fa63df6fb1288ecd32390a098c51f6199e56dce8bae61236352db014ac067a` |

OPPO 会拦截未激活测试插件的后台 Provider 调用。从影渡前台启动插件并选择「仅本次允许」后，隔离包的 sonyCameraAppOriginals 测试通过。本次未验证首次配对、同次拍摄双格式和线上首次安装。普通 Wi-Fi 下正式版同步目录超时。
