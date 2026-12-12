# 影渡 1.0.0 发布包实机验收

2026-12-13，Android 构建号 1000000。主应用及三个协议 APK 已通过 Release 构建、签名和内置插件一致性检查。

| 设备 | 已有开发版验证范围 | 本批发布包 |
| --- | --- | --- |
| Panasonic DMC-GX85 固件 1.30 | JPG、RW2 原件 | 等待真机导入复核 |
| Sony ILCE-7S 固件 3.20 | JPG 原图、机身从 RAW 转换的 JPG | 已验证两种来源均保存 JPEG，断网冷启动可逐张查看 |
| ez Share 实体卡 | JPG、ARW 原件 | 等待实卡导入复核 |

OPPO Find N2（Android API 36）已安装本轮主程序。已从插件管理打开随附插件，确认弹窗显示机型和 APK 版本，例如「安装 ezShare 插件 · 1.0.0」。相机导入结果见上表。

## Sony α7S 一代实测结果

手机连接 ILCE-7S 热点，打开主应用显示相机相册 30 张。测试前从手机回读主应用和 Sony 插件 APK，SHA-256 与下方对应文件一致。从相机相册分别选取一个 JPG 来源和一个 ARW 来源执行导入，两项任务均显示已保存 1/1。在 Pictures/GX85Sync 核对实际文件如下。

| 相机条目来源 | 保存格式 | 像素 | 字节 | 手机文件 SHA-256 |
| --- | --- | --- | ---: | --- |
| JPG | JPEG | 3232 × 2424 | 3577856 | `a833eee86c7b49e65abf6ab786644d6c3b4fd0d042f877e0aa5bc61ee46df6c0` |
| ARW | JPEG | 1616 × 1080 | 160698 | `3298b071b9835002b8735010b033eeed88790dd29f5fcc8392b50ce00fbb380c` |

关闭 Wi-Fi，强制停止并重新启动主应用，本地相册显示两张照片，打开第一张并滑至第二张成功。上述摘要用于标识手机保存结果。本轮未与存储卡上的 JPG 源文件逐字节比对。

## 待验收 APK 的 SHA-256

```text
978ae5c43f1da31f57d6baaaf33f8166f875e6c49212ea9a94cc336e04cff354  CamFerry-1.0.0.apk
b224ae8b80dedb5fb05f8c493081f2ef7255c63dbb5740b0c93ff7e8ca43d4e8  gx85-1.0.0.apk
9c0e26ffbb72130706872a4750faec000ed404acf51d8d37f0f47ef772fa4c38  sony-1.0.0.apk
bdae246ddb8d9de128518a0c01dfdceb462edfe4ea980756af9400935b1ce56e  ezshare-1.0.0.apk
```
