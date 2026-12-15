# 影渡与 Sony α7S 机内同步安装指南

**只用相机自带的「发送到智能手机」传 JPG**，在影渡的「插件管理 → 可离线安装」选择 Sony α7S 即可。此模式下 ARW 会由相机转换为 JPG。

**要浏览存储卡并导入 ARW 原件**，请按下表安装三个组件。已在第一代 α7S（ILCE-7S，固件 3.20）和 OPPO Find N2 上验证。其他机型尚未验证。

| 下载 | 安装位置 | 用途 |
| --- | --- | --- |
| [影渡 1.0.4](https://github.com/kitsch-9527/camferry/releases/download/v1.0.4/CamFerry-1.0.4.apk) | Android 8.0 及以上手机 | 浏览、选片、导入 |
| [SonyCam 1.0.0](https://github.com/kitsch-9527/camferry/releases/download/sonycam-v1.0.0/sonycam-1.0.0.apk) | 同一部手机 | 连接机内 CamFerry，可与原 Sony α7S 插件共存 |
| [CamFerry Camera 0.4.2](https://github.com/kitsch-9527/camferry/releases/download/camera-v0.4.2/CamFerry-Camera-0.4.2.apk) | 下载到电脑，通过 USB 安装到相机 | 提供原图及缩略图读取服务 |

## 机内应用界面

| 等待连接 · 按中心键查看网络详情 | 传输中 · 保持手机连接相机热点 |
| --- | --- |
| ![机身显示 DIRECT 热点、密码与访问码](../site/images/screenshots/sony-camera-pair.png) | ![机身显示原件发送进度及已发送文件数](../site/images/screenshots/sony-camera-transfer.png) |

图为 0.4.2 模拟器截图，使用示例数据。请以自己相机屏幕上的 Wi-Fi 密码和六位访问码为准。

## 1. 手机端安装与升级

1. 手机先连接互联网。下载并安装 `CamFerry-1.0.4.apk`。已有影渡可直接覆盖安装，或从「应用更新」升级。
2. 打开影渡 → 插件管理 → 同步插件，找到 `sonycam` 并安装。若同步超时，下载上表中的 `sonycam-1.0.0.apk`，在「插件管理 → 选择本地 APK」打开。按系统提示确认安装。
3. 在「已安装插件」中选用「CamFerry · Sony 机内同步」。已安装 SonyCam 1.0.0 的用户无需重装。其他品牌用户只需在插件管理中安装或更新对应的内置插件。

## 2. 用电脑安装机内应用

这是第三方机内应用。安装前请备份重要照片，确保相机电量充足。机内包沿用 0.4.1 的开发签名，已验证可以覆盖升级。不要先卸载或清除数据，否则需要重新配对。

1. 在电脑上下载上表的 `CamFerry-Camera-0.4.2.apk` 和 [Sony-PMCA-RE 安装工具](https://github.com/ma1co/Sony-PMCA-RE/releases)。从对应发布页下载 `SHA256SUMS` 可核对文件。
2. 退出相机上的 CamFerry，将「USB 连接」设为 **MTP**，开机并用支持数据传输的 USB 线连接电脑。
3. 打开 pmca-gui，依次选择 **Install app → Select an apk → Open apk…**，选中机内 APK，再点 **Install selected app**。也可在安装工具所在目录执行以下命令，文件名按实际路径调整。

   ```sh
   pmca-console install -f CamFerry-Camera-0.4.2.apk
   ```

4. 等待工具报告安装成功再断开 USB。从相机应用列表启动 **CamFerry**。安装无需刷写固件或开启调试。若找不到相机，先核对 MTP 模式和数据线。遇到签名冲突请停止安装并核实旧包来源。

## 3. 配对与传图

1. 在机身按拨轮中心键查看 Wi-Fi 名称和密码。手机连接对应的 DIRECT 热点，遇到无互联网提示时选择保持连接。仅在可信的相机直连网络上使用，照片和首次配对信息通过 HTTP 传输。
2. 在影渡选择「CamFerry · Sony 机内同步 → 已连接，查找相机」。按提示允许打开插件。首次连接时核对机身编号，输入相机显示的六位访问码。Wi-Fi 密码和访问码用途不同。
3. 已绑定其他手机时，先断开原手机，在机身按一次 Fn 添加手机，再在新手机点「重试」。机身熄屏时先按键唤醒。原手机的配对信息会保留。
4. 选片后确认导入。可以继续滚动浏览，点击底部「查看任务」检查进度。默认保存到 `Pictures/GX85Sync`。只拍 RAW 时不会额外生成 JPG。
5. 传输完成后，亮屏状态按 MENU 退出机内应用。回到普通网络后再同步插件或检查更新。
