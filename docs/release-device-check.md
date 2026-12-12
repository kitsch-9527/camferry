# 影渡 1.0.0 发布包实机验收

2026-12-13，Android 构建号 1000000。主应用及三个协议 APK 已通过 Release 构建、签名和内置插件一致性检查。

| 设备 | 已有开发版验证范围 | 本批发布包 |
| --- | --- | --- |
| Panasonic DMC-GX85 固件 1.30 | JPG、RW2 原件 | 等待真机导入复核 |
| Sony ILCE-7S 固件 3.20 | JPG 原图、机身从 RAW 转换的 JPG | 等待真机导入复核 |
| ez Share 实体卡 | JPG、ARW 原件 | 等待实卡导入复核 |

本轮使用 OPPO Find N2（Android API 36）。安装阶段发现原内部测试主应用与 GX85 插件的签名和发布包不同，系统拒绝覆盖安装。三台设备的导入结果将在使用下列文件完成验收后更新。

## 待验收 APK 的 SHA-256

```text
3f9387b7d562fc4125bea05670c14e3772b6aade960f0fc81730e4dedc89d4ec  CamFerry-1.0.0.apk
e4275fddb35514268e7d01b1e2f26f42c3ab02b6d5f5bbbd16fc2d4db1b7bc9d  gx85-1.0.0.apk
7198cb93095344c4421bd3763fcbb8220011127355ae842036b420948d6e411b  sony-1.0.0.apk
6954a0d20940fc3de422928403dcea277f2fb4738a285ed37823b7dc87ae3d61  ezshare-1.0.0.apk
```
