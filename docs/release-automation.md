# 影渡自动签名和发布

首次启用前，将工作流、构建配置、脚本和配套应用代码一起合入 main。日常 push、PR 和 QA 运行 Debug 检查，不使用正式签名。正式发布由维护者从 GitHub Actions 手动启动，后续步骤自动完成。

## 独立插件

在 CamFerry release 选择 main，填写 plugin 为 `sonycam`、version 为 `0.4.0`。先生成候选包，在影渡正式版验证首次安装、原 Sony 插件共存、配对、导入和覆盖升级。确认机内应用已可获取后再勾选公开发布。公开标签为 `sonycam-v0.4.0`，保留主程序的 Latest 标记。手机联网进入「插件管理 → 在线插件目录 → 同步插件」，确认安装后再切换到相机 Wi-Fi。

本机执行 `python3 scripts/release.py build 0.4.0 --plugin sonycam`，输出在 `dist/sonycam-v0.4.0/`。版本名必须与模块一致，构建号采用模块 versionCode，同一包每次发布必须递增。目录按照包名合并，校验插件要求的主程序构建号和 API。机内应用使用独立安装途径，不进入手机目录。

### 扩展机型和品牌

- 共享协议的机型优先复用插件。增加设备识别和传输测试，验证后更新 Android 元数据及 `plugins/independent.json` 的 models，递增模块版本。登记机型只改变目录说明，不会增加驱动能力。
- 新协议使用独立 ID，遵循 `[a-z][a-z0-9_]*`。参考 plugin-api-v1.md 和 SonyCam，实现 `plugins/<id>` 下的单一 release 变体，包名为 `dev.camferry.plugin.<id>`，当前最低 SDK 为 26。按实际兼容性声明 minHost、minApi、maxApi。
- 在 settings.gradle.kts 注册 `:<id>-provider`，在根 build.gradle.kts 加入正式签名列表。在 independent.json 登记 brand、name、models、notes。在 check.yml 和 scripts/test-protocols.sh 增加构建及装机测试，覆盖与现有插件共存。不要把插件加入主程序内置列表。
- 同一品牌不同协议可并存。包名一旦发布不要重用。旧客户端根据 notes 展示品牌、机型和配套要求。

## 主程序及内置插件操作（plugin 留空）

1. 打开 [Actions](https://github.com/kitsch-9527/camferry/actions)，选择 **CamFerry release → Run workflow**，分支选 main，填写版本号，例如 `1.0.0`。版本号不带 v。
2. 默认只生成候选包。需要公开上线时勾选 **公开发布并更新稳定目录和官网**。先检查提交、版本和勾选状态。重新运行会重新构建，不能假设输出与上次候选包逐字节一致。
3. 自动检查通过后，在 production 审批页核对本次提交，尤其检查工作流、Gradle 和发布脚本的变更。批准后，正式签名任务会读取密钥。只批准可信的 main 提交。
4. 在运行页下载 verified-release。包含主包、三个独立插件、SHA256SUMS 和目录草稿 index.json。仓库公开，能访问构建产物的用户也能下载候选包。仅限内部验证时使用下方本地命令。
5. 勾选公开发布时，流程创建草稿、回读附件校验、公开 Release、匿名重新下载比对，再提交稳定目录并调用 Website 部署官网。发布过程中保持 main 不变。手机端检查更新后仍由用户确认安装。

版本格式为 X.Y.Z，X 为 1 到 999，Y、Z 为 0 到 999。当前采用应用和三个插件同步发版，四个包的 Android 构建号均为 X × 1000000 + Y × 1000 + Z。1.0.0 对应 1000000，1.0.1 对应 1000001。开发构建与 QA 沿用原有版本参数。版本必须高于稳定目录中已有的构建，已发布标签不可覆盖。

## 密钥存储

- 本机密钥库位于 `~/.android/camferry/release.jks`。目录权限 700，文件权限 600。密码和别名从 macOS 登录钥匙串的 dev.camferry.release 服务、signing 账户读取。
- GitHub 仓库的 production 环境保存 CAMFERRY_JKS 与 CAMFERRY_CREDENTIALS。仅允许 main 分支，需 kitsch-9527 审批。签名任务只有仓库读取权限。临时密钥位于工作目录外，任务结束清理。发布任务另用短期 GITHUB_TOKEN 写入 Release 和目录。
- [发布脚本](../scripts/release.py)固定原始签名证书的 SHA-256，校验包名、版本、最低系统、接口兼容性和内置 APK。构建进程能接触签名材料，禁止对不可信的代码执行签名，也不要上传 Gradle 调试日志或缓存。
- GitHub Secrets 无法作为可恢复的密钥备份。另行保留密钥库和密码的离线加密备份，分别保管，验证恢复后证书指纹一致。

## 本机检查

在项目根目录运行以下命令。第二条命令只核验已构建的 APK，不上传文件。

```sh
python3 scripts/release.py build 1.0.0
python3 scripts/release.py verify 1.0.0
(cd dist/v1.0.0 && shasum -a 256 -c SHA256SUMS)
```

仅在重建 GitHub 环境或恢复同一把密钥时，确认 production 保护规则后使用已登录的 GitHub CLI 执行 `python3 scripts/release.py provision`。该命令会覆盖两个环境机密。

## 中断恢复

- 签名或验收失败时不发布。草稿回读失败时先检查草稿和附件，避免重名重建。
- Release 已公开但目录写入失败时，先复核公开附件和本次 verified-release 的摘要。核对 main 的最新目录，只合并本次发布涉及的包，保留其他包的最新记录。不要重签同名附件。
- 目录更新成功但页面部署失败时，单独在 main 重跑 Website。撤回故障版本时同步处理 Release 附件、目录和下载入口，已安装用户使用更高构建号的修复版本。
