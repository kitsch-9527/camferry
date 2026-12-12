# CamFerry · 协议中心与 GitHub 发布架构

> 本文保留目标架构与研究依据。当前实现使用 ContentProvider API 1，GX85 已拆为独立 APK。开发请参阅[架构总览](camferry-architecture.md)、[数据模型](data-model.md)和[基座契约](host.md)。

本版替代早期的全内置发布设想。现有 0.1.1 仍使用单一 LUMIX 实现。下文描述目标版本。已添加的工作流覆盖现有 App 检查、Debug 包和官网预览部署。

## 用户从哪里开始

相机首页右上角「添加相机」打开协议中心。默认列出已安装和最近使用，搜索支持品牌、别名、精确型号。机型页说明适用固件、连接模式、实际输出格式、限制、包大小和来源。用户只选型号，系统解析所需协议。GX85 随安装提供，离线首次使用可直接连接。

| 机型页的状态 | 主操作 | 结果 |
| --- | --- | --- |
| 已内置或已安装 | 连接 | 展示该机型引导，切到相机 Wi-Fi，核对设备描述 |
| 有兼容稳定包 | 下载并安装 | 展示版本与大小，允许取消；校验后打开系统安装器，返回时重新查包 |
| 仅有预览 | 查看测试范围 | 用户主动选择预览通道后安装 |
| 已连接无外网热点且缺包 | 稍后下载 | 保存机型，提示切回互联网，下载后引导重连 |
| 需要更高宿主版本 | 更新 CamFerry | 升级后重新评估协议兼容性 |
| 暂无适配 | 参与机型验证 | 打开预填型号的 GitHub Issue Form |
| 传输进行中 | 查看任务 | 延后安装、禁用、切换和卸载，直到释放会话 |

**ILCE-7S 示例**。搜索 A7S 时把第一代与 II、III 分开。当前页面只展示待适配。未来安装 Sony 传图包后，提示在相机上选择「发送到智能手机」，再选择由手机挑选或接收相机选片。按当次服务声明显示浏览网格或待接收清单。RAW 转出的 JPEG 标为「相机转换 JPEG」，原始尺寸与原始格式分开显示。只有能验证文件类型及来源才标为原件。[索尼说明](https://helpguide.sony.net/ilc/1420/v1/en/contents/TP0000301907.html)

## 协议边界

单仓库 camferry。现有 app 和 site 继续作为入口。计划新增 camera-api（领域模型）、camera-ipc（AIDL 与版本协商）、contract-tests、adapters/lumix、plugins/sony-transfer 和 catalog。按协议族维护实现，按机型和固件提交验证记录。宿主拥有媒体写入、目录选择、队列、通知和诊断导出。插件只处理协议和会话。内置和独立实现共用领域契约。[原有模型与 GX85 映射](camferry-architecture.md)

独立插件是无桌面入口的 Android APK。宿主按声明的服务 action 查询，使用 Android 包可见性声明，核对签名、包名和组件后显式绑定。服务端每次调用校验调用 UID 对应的宿主身份和证书。宿主与插件可分别使用独立发布密钥，通过固定信任根签名的目录绑定身份。PR 沙箱使用不同包名和测试证书。插件自身持有网络权限，按会话绑定选中的 Network，宿主只向其交付相机会话所需的数据。独立 APK 的网络访问需要源码审查，接口约束本身无法阻止任意联网。[Android AIDL](https://developer.android.com/develop/background-work/services/aidl)

| 调用 | 模型与生命周期 |
| --- | --- |
| describe / probe | 返回接口版本区间、协议 ID 和候选，探测限制到用户选定网络。设备名只参与匹配 |
| connect / disconnect | 异步事件携带 requestId、sessionId 和递增序号。授权等待允许取消，关闭可重复调用 |
| capabilities | 按会话协商 Browse、ReceiveSelection、Thumbnail、Transfer、KeepAlive、PowerControl。能力变化时刷新 UI |
| list / receiveSelection | 游标分页或相机选片事件，统一输出 MediaRef。单页限制条数和序列化字节数。推送事件以批次 ID 去重 |
| transfer / cancel | 传递可关闭的 ParcelFileDescriptor 管道写端，宿主读端校验长度、类型和摘要。控制消息传元数据，大文件走管道。完成同时要求 EOF、成功事件和文件校验通过 |
| heartbeat / getPowerPolicy | 仅在能力已验证时启用。未知能力返回 unsupported，传输无需依赖该接口 |

接口主版本不相交时拒绝绑定。次版本只追加可选字段和新方法，保留已有事务编号。插件进程死亡后关闭管道，丢弃旧会话回调，任务进入等待重连。重连先核对设备、存储卡和资源代际，再获取新 URL。只有确认同一原件且设备支持范围读取时才续传字节，否则重下当前文件。已完成原件保留。

在已有 CameraAsset 上增加 sourceFormat、deliveredFormat、conversion、pixelSize、byteLength、originConfidence。未知来源用 unknown。用本机设备键、卡标识、对象 ID、代际和输出规格去重，身份不足时让用户确认冲突。仅有缩略图时不开放原件下载。

## Sony 7.7.0 的证据和验证

本地静态分析发现 DeviceDescription 结合 SonyImaging 或 Bloggie 的 modelName 与 ContentDirectory 识别 DLNA 拉取，XPushList 对应推送分支。GetPushRootContainer 使用 PushRoot。BrowseDirectChildren 按 ObjectID、起始项、请求数与排序条件浏览。ResTag 区分 JPEG_TN、JPEG_SM、JPEG_LRG 和内部回退标签 PN_ORIGINAL。回退标签无法证明原始格式。另有 Scalar Web API、PTP/IP 和遥控模式下的 setAutoPowerOff。反编译有 35 处报错，尚未把这些路径对应到 A7S 实机。

先分别在相机选片和手机选片下记录脱敏设备描述、服务列表、容器与资源类型，然后选定适配器。测试 JPG、RAW、RAW+JPG、同名文件、分页、拒绝、掉线和相机退出。提交合成响应和自有测试图。第三方 APK、反编译源码和真实设备标识留在仓库之外。

## 传图期间与完成后的休眠

宿主在活动传输期间使用前台服务和带超时的局部唤醒锁，任务结束、取消和异常均释放。相机端由插件区分正常流量、协议规定的保活和用户允许的临时电源设置。上传或下载繁忙时暂停额外探测。保活间隔按实测机型配置，连续超时转入等待重连，提示唤醒相机。

传完默认释放会话，可选「继续选片 5 分钟」。倒计时期间只在实测支持时维持会话。若需改动机身持久设置，必须先读原值并显示恢复方式，用户同意后记录恢复任务；断线时下次连接同一设备再核对，避免覆盖用户后来调整的值。首版优先使用会话级机制。A7S 先引导手动设置机身节电时间，实测前不承诺持续唤醒。[机身节电说明](https://helpguide.sony.net/ilc/1420/v1/en/print.pdf#page=168)

验收对比连接空闲、连续下载、两张之间长间隔、完成后继续选片及手机锁屏。每项观察至少两个机身节电周期，记录实际断开时间、固件、模式和恢复结果。

## GitHub 作为发布基础设施

| 资源 | 责任 |
| --- | --- |
| Repository、PR、CODEOWNERS | 分路径审查协议、宿主、目录、工作流。新机型提供别名、固件、能力及证据 |
| Issues、Discussions、Projects | 接收故障与机型申请、组织测试、跟踪待验证到已发布的状态。用户预览脱敏摘要后主动提交 |
| Actions、Artifacts | 在无发布密钥的 PR 环境构建配套测试宿主与插件，绑定提交 SHA，保留 7 天 |
| Environments、Releases | 受保护的发布任务分别签名。正式 APK、校验和、版本说明和机型证据快照随固定 tag 发布 |
| Pages | 静态官网、兼容表、使用与开发文档、签名更新目录。APK 下载走 Releases。[Pages 限制](https://docs.github.com/en/pages/getting-started-with-github-pages/github-pages-limits) |

### 目录和升级顺序

官网和 App 共用 catalog/v1/index.json 及独立签名。目录含 schemaVersion、revision、生成和过期时间、channels、components、models、revocations。每个组件记录 id、包名、服务名、证书 SHA-256、versionCode、最低 Android、接口版本区间、宿主版本区间、大小、文件 SHA-256 和固定 Release URL。机型引用组件与验证状态，未发布组件无安装入口。

App 内置目录公钥及基础机型表。联网时每天最多自动刷新一次，也可手动检查。先核验原始字节签名、时间和单调递增 revision，再原子替换本地缓存。失效或离线时保留已验证安装包的本地使用能力，暂停新安装。自动下载仅在用户开启且网络条件允许时执行。校验下载摘要和 APK 签名、包名、版本、最低 API 后交 Android 确认安装。取消后保留旧版。宿主更新必须保证与启用插件有共同接口版本，跨主版本先发布双版本兼容过渡包。故障版本从新目录撤回，已安装用户可禁用插件，修复版用更高 versionCode 重新发布。[系统安装器](https://developer.android.com/reference/android/content/pm/PackageInstaller)

### 自动化与部署

1. 以 GX85Sync 为仓库根，主分支 main。公开前整理 README、署名、许可证和图片授权，检查签名文件与第三方材料排除情况。现有 check.yml 跑单测、Lint 和 Debug 构建。Pages 设置选择 GitHub Actions，首次手动执行 Website，之后 site 变更自动部署。公开预览只上传 site，仓库链接由运行环境生成。
2. 插件阶段扩展 CI。按变更路径构建模块，公共接口变动跑全矩阵。每个 PR 跑合成协议回放、取消、乱序回调、断流、进程死亡、安装升级、权限与旧版本兼容测试。模拟器覆盖 API 26、28、29 和当前目标版本。真机验证记录具体提交、APK 摘要、机身固件、每项能力和失败样例。预览与稳定通道独立。
3. 规划 app-vX.Y.Z 和 sony-transfer-vX.Y.Z 两类受保护标签。构建任务生成未签名包，隔离签名任务仅处理已审核产物，强制检查正式证书，拒绝 Debug 签名。先建草稿、上传、回读核对，再公开 Release。保持原 GX85Sync 签名以支持升级。发布密钥由维护者备份，工作流通过 GitHub Environments 获取授权。
4. 发布任务显式调用目录与 Pages 工作流，串行读取所有已批准组件、校验兼容性、生成签名目录和网站快照，发布后探测链接。目录部署失败时保留上一版，可从已发布附件重新生成。避免依赖 GITHUB_TOKEN 创建的 Release 再触发普通事件。[GitHub 事件规则](https://docs.github.com/en/actions/concepts/security/github_token)
5. 官网保留下载、兼容表、帮助、贡献四个入口。选择机型后显示所需 App 与插件版本、验证记录和下载顺序。仓库迁移前维持旧目录地址或发布过渡版本。照片和连接过程完全本地，GitHub 只承担项目协作和资源分发。
