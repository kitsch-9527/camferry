# GX85 协议样例

可在带虚拟 Wi‑Fi 的 Android Emulator 上，使用现有 GX85Sync App 连接本例。需要 Python 3.9 及以上。

```sh
python3 examples/gx85/fixture.py
```

从项目根目录执行。启动虚拟机，安装 Debug APK，在 App 设置把相机 IP 改成 `10.0.2.2`，关闭「官方 App 模式（accctrl）」。返回连接页打开相册，选 JPG 并同步。可加 `--photos 123` 测试跨页，或加 `--download-delay 2` 延长批量导入以便同时打开系统相册。

样例走现有 GX85 的 SSDP、设备描述、DLNA 分页、缩略图与原件读取。提供的 JPEG 是程序生成的测试图案。真实相机授权、RAW、不同固件与手机 ROM 的交互仍要分别用真机或专用 fixture 验证。现有 JVM 测试提供 cam.cgi 的应答样例。结束时按 Ctrl+C 停止样例服务器。

[适配器接口、数据模型和投稿验收规则](../../docs/camferry-architecture.md)
