# 影渡 1.0.0 发布包实机验收

2026-12-13，Android 构建号 1000000。主应用及三个协议 APK 已通过 Release 构建、签名和内置插件一致性检查。

| 设备 | 已有开发版验证范围 | 本批发布包 |
| --- | --- | --- |
| Panasonic DMC-GX85 固件 1.30 | JPG、RW2 原件 | 同一照片双格式导入，两个原件 SHA-256 均与相机一致，离线切换通过 |
| Sony ILCE-7S 固件 3.20 | JPG 原图、机身从 RAW 转换的 JPG | 已验证两种来源均保存 JPEG，断网冷启动可逐张查看 |
| ez Share 实体卡 | JPG、ARW 原件 | 两个原件 SHA-256 均与卡端一致，离线查看通过 |

OPPO Find N2（Android API 36）已安装本轮主程序。已从插件管理打开随附插件，确认弹窗显示机型和 APK 版本，例如「安装 ezShare 插件 · 1.0.0」。相机导入结果见上表。

## Sony α7S 一代实测结果

手机连接 ILCE-7S 热点，打开主应用显示相机相册 30 张。测试前从手机回读主应用和 Sony 插件 APK，SHA-256 与下方对应文件一致。从相机相册分别选取一个 JPG 来源和一个 ARW 来源执行导入，两项任务均显示已保存 1/1。在 Pictures/GX85Sync 核对实际文件如下。

| 相机条目来源 | 保存格式 | 像素 | 字节 | 手机文件 SHA-256 |
| --- | --- | --- | ---: | --- |
| JPG | JPEG | 3232 × 2424 | 3577856 | `a833eee86c7b49e65abf6ab786644d6c3b4fd0d042f877e0aa5bc61ee46df6c0` |
| ARW | JPEG | 1616 × 1080 | 160698 | `3298b071b9835002b8735010b033eeed88790dd29f5fcc8392b50ce00fbb380c` |

关闭 Wi-Fi，强制停止并重新启动主应用，本地相册显示两张照片，打开第一张并滑至第二张成功。上述摘要用于标识手机保存结果。本轮未与存储卡上的 JPG 源文件逐字节比对。

## Sony 实测批次 APK 的 SHA-256

```text
978ae5c43f1da31f57d6baaaf33f8166f875e6c49212ea9a94cc336e04cff354  CamFerry-1.0.0.apk
b224ae8b80dedb5fb05f8c493081f2ef7255c63dbb5740b0c93ff7e8ca43d4e8  gx85-1.0.0.apk
9c0e26ffbb72130706872a4750faec000ed404acf51d8d37f0f47ef772fa4c38  sony-1.0.0.apk
bdae246ddb8d9de128518a0c01dfdceb462edfe4ea980756af9400935b1ce56e  ezshare-1.0.0.apk
```

## ez Share 实卡验收

本次使用优化本地相册后的 1.0.0 候选包。通过主程序安装随附 ez Share 插件，从手机回读主程序和插件 APK，摘要与本批文件一致。设备根目录显示 16 个文件夹，混合目录首屏列出 30 张照片。分别从两个目录导入一份原件，两次任务均显示已保存 1/1。独立读取卡端文件并与手机保存结果比对如下。

| 原件 | 字节 | 卡端与手机共同的 SHA-256 |
| --- | ---: | --- |
| JPG | 4,227,072 | `3a92d8e9f6bde506cebef0c6b6890778c54cb2ee88cc886bcb45c7a4d877a74e` |
| ARW | 14,647,296 | `680ffd5f9257a9c686bbe9ea7f2592bd93d95b3930e77f9cfe8c36d7ca5a9228` |

断开 Wi-Fi 后冷启动，按 ez Share 筛选可见两张照片，打开 RAW 条目并滑至 JPG 成功。

本批主程序和 ez Share 插件的 SHA-256 如下。

```text
95d58bd68631e5f3a4b691fa42c8baf67a7a185a0132bddc53d79c42861fa587  CamFerry-1.0.0.apk
ffb210871aac70b563c627484087663af8bb3decf33b97d3a0281f5cd4b12acb  ezshare-1.0.0.apk
```

## Panasonic DMC-GX85 实机验收

OPPO Find N2 从影渡安装随附的 GX85 插件。首次连接未取得相机描述，重新加入机身热点后，相册报告 159 张照片。选取同一照片的 JPG＋RAW，确认页显示 1 张照片、2 个文件，任务最终显示已保存 2/2。两份手机文件的 SHA-256 均与通过相机 Wi-Fi 独立复读的原件一致。

| 文件 | 字节 | 相机与手机共同的 SHA-256 |
| --- | ---: | --- |
| JPG | 3,734,528 | `0ecea3881ed5b618da59c9dbfaabe372c9dff71c34aa37c6ee05ad0168480ff4` |
| RW2 | 19,601,920 | `cbb9350f39cb75319b1c1ac0b3bdbc5ee8ea46623814b9871a771659780180f9` |

断开 Wi-Fi，强制停止并重新打开影渡。按 GX85 筛选后显示一张 JPG＋RAW 配对照片，打开后可切换 RAW。测试结束已恢复手机 Wi-Fi。

本次回读手机主应用和 GX85 插件，均与本批 APK 摘要一致。

```text
95d58bd68631e5f3a4b691fa42c8baf67a7a185a0132bddc53d79c42861fa587  CamFerry-1.0.0.apk
297fcf711210dceb9223609dfd7f9da4449a751583d36e6892b49ac9eff9caee  gx85-1.0.0.apk
```
