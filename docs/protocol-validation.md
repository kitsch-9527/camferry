# 协议基座 · Android 8 验证记录

2026-12-12 · 底座构建 8 · Android Emulator API 26 arm64 · [会话与资源模型](data-model.md)

## 可以使用的范围

首页点「选择相机协议与管理插件」。底座与插件必须来自同一次构建并使用同一签名。按设备选择协议，可单项或整页导入。首次在 Android 8 或 9 导入时，请允许访问照片和文件，底座会继续刚才的操作。

| 设备 | 已实现路径 | 证据与限制 |
| --- | --- | --- |
| GX85 | 专用相册、统一 Session、批量准备与原件读取 | 本次回放固件 1.30 的脱敏 XML。照片内容使用程序生成的 JPEG。旧版本有[真机报告](gx85-notifications-2026-12-12.md)，本次没有重新连接实体机 |
| Sony α7S 一代 | 在机身选择发送到智能手机。输入 IP 后尝试 SSDP，也可直接填设备描述 HTTP URL。ContentDirectory 浏览、分页、JPEG 交付 | 依据[静态分析](platform.md)构造响应。默认 IP 192.168.122.1 是可覆盖的候选值。验证了显式描述地址，未验证实体相机发现、授权、PushRoot 交互、推送确认或保活。未实现 PTP/IP、ARW 原件或远程控制 |
| ezShare | 默认 192.168.4.1。探测 client 或 pdclient.cgi，枚举目录，按页读取 JPG 和 JPEG，支持完整 200 或从零开始的完整 206 | 依据[接口记录](ezshare-compatibility.md)构造两种 XML。尚需实卡核对 type、字符编码、imgURL 是否交付原件及断线行为。无写卡操作 |

共用协议目录与只读管道位于 [transfer-provider](../plugins/transfer)。两个 flavor 各自生成独立 APK。相机请求限定目标主机，禁用代理与重定向。仅 Debug 可用回环地址，实际网络使用指定 Wi-Fi。新插件不申请定位、附近设备或电池白名单权限。

## 这次验证了什么

[仪器测试](../app/src/androidTest/java/com/kitsch/gx85sync/TransferTest.kt)经过签名验证、跨进程 Provider、真实下载队列、前台服务与 Android 文件发布。模拟服务只替代相机端。建议在独立虚拟机执行，脚本会安装测试 APK、授予旧系统读写权限并保存测试照片。

1. GX85 使用 [device.xml](../app/src/test/resources/gx85/device.xml) 和 [first.xml](../app/src/test/resources/gx85/first.xml)，替换网络地址。检查通用与专用列表的资源身份一致、准备、导入及断开后拒绝旧会话。
2. Sony 验证含特殊字符的容器、翻页、仅缩略图、交付 JPEG、重连隔离。
3. ezShare client 验证目录名、时间参数、下载地址和 Range。
4. ezShare CGI 验证分支回退、目录路径编码及完整 206 响应。
5. 拒绝普通网页和指向其他主机的照片地址。
6. 注入半途断开的字节流与错误 Content-Range，确认自动重试后只发布完整文件。
7. 批量导入两张照片，重复选择只下载一次，拒绝预览混入。

本地结果为核心 27 项、应用 23 项、虚拟机 7 项全部通过。另从界面操作两种新插件，验证 Android 8 撤销权限后重新授权会自动继续。多次执行累计落盘 30 份同一测试图，全部匹配 [sample.jpg](../examples/gx85/sample.jpg) 的 SHA-256 `cf4e49a42516e3cfa640fde20945c1840ca4f936ef4e45ed0734494f22408a01`。最终临时文件和恢复记录均为零。此计数包含重复运行，不代表 30 张独立照片。

## 复现

```sh
./gradlew :camera-core:test :app:testDebugUnitTest :app:assembleDebug :app:assembleDebugAndroidTest :gx85-provider:assembleDebug :transfer-provider:assembleDebug
bash scripts/test-protocols.sh emulator-5562
```

将序列号改成当前空白 API 26 虚拟机的编号，确认虚拟 Wi-Fi 已启用。GX85 回放通过虚拟 Wi-Fi 本机地址的 60606 端口提供响应。若虚拟机已装其他签名的同名插件，请使用新的测试机。

手工验证可运行 `python3 examples/transfer/fixture.py`，另开终端执行 `adb -s emulator-5562 reverse tcp:18485 tcp:18485`。Sony 地址填 `127.0.0.1:18485/desc`，ezShare 填 `127.0.0.1:18485`。验证后关闭服务并运行 `adb -s emulator-5562 reverse --remove tcp:18485`。

[持续集成](../.github/workflows/check.yml)包含编译、单测、Lint 与 API 26 虚拟机回归。[QA 演练](../.github/workflows/qa.yml)生成 host 8/9、四种插件各 1/2 和两份版本目录。已在本地演练构建及目录校验，未发布稳定版。
