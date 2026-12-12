# CamFerry 数据模型与导入恢复

2026-12-12 · Android 8.0 起 · 插件 API 1

[架构总览](camferry-architecture.md) · [插件接入与消息示例](host.md) · [Kotlin 类型定义](../camera-core/src/main/kotlin/camferry/Camera.kt)

## 从相机目录到手机文件

一张照片可以同时提供缩略图、JPG 和 RW2。界面按照片展示，队列按原件执行。选择两种格式产生两条独立任务，某一条失败时只恢复未完成的资源。

| 类型 | 字段与语义 | 有效范围 |
| --- | --- | --- |
| Source | adapter 为插件包名，device 为设备身份，storage 为介质身份，三者均非空白 | 跨连接匹配的前提是插件能稳定识别来源 |
| Session | source、sessionId，提供 list、prepare、open、close | 一次连接，断线后重新获取 |
| Folder / Cursor | 目录 id、title。游标由 session、folder、token 组成 | 根目录用空串，游标只在原会话和原目录复用 |
| Page | folders、media、next | 首次请求无游标，next 为空即结束 |
| Media | title、kind、assets、capturedAtMillis | 拍摄时间可缺失，单位为毫秒。标题用于展示 |
| Asset | key、role、deliveredFormat、sourceFormat、size | size 为非负字节数或未知。源格式可省略 |
| Transfer | stream、start、total、capturedAt | 读取方负责关闭，长度与时间可未知 |

Kind 允许 PHOTO、VIDEO、FILE、UNKNOWN。Media.originals 只返回 ORIGINAL。通用界面通过 Media.importable 筛选可导入的照片，支持单项和整页。PREVIEW 永远排除。ORIGINAL 支持 JPG、RW2，明确转换的 CONVERTED 和来源未核实的 DELIVERED 仅接受 JPG。Sony 的 JPEG_LRG 不能证明相机拍摄时保存的格式，也不能证明一定发生了转换，使用 DELIVERED。

## 身份与去重

`ResourceKey = (Source, folder, objectId, generation, variant)`。同一目录内，objectId 指向对象，generation 区分编号复用后的不同内容，variant 区分同一代对象的多个资源。连接令牌、下载 URL、列表页码都不进入键。

摘要按 adapter、device、storage、folder、objectId、generation、variant 排序。每段先写 Kotlin String.length 的十进制值（UTF-16 代码单元数），再写冒号和原字符串，整体以 UTF-8 编码做 SHA-256，输出小写十六进制。保留大小写、分隔符与空根目录。该摘要标识资源，文件内容校验另行处理。

| 路径 | 当前身份策略 | 限制 |
| --- | --- | --- |
| 通用插件 | 从连接结果取得来源，结合请求目录和每个 asset 的 id、generation、variant。目标名采用 `CF_<digest>.<扩展名>` | 新插件无法可靠识别来源时应使用会话范围身份，放弃跨会话自动恢复 |
| GX85 | device 取 UDN，缺失时回退 friendlyName，storage 固定为 card，generation 默认取标题。原件用 JPG、RW2，预览用 thumb、large | 换卡后重复编号和标题可能碰撞。新相册按 mediaId 和类型判断。保留 remoteId 供相机请求，旧文件仍可在本地相册查看，重新导入旧照片可能产生副本 |

mediaId 将 variant 替换为固定的 media 后计算摘要，使同一代 JPG、RW2 共用相册行。完整的 ResourceKey.digest 仍分别标识两项任务。GX85 文件命名为 `GX85_<mediaId>.<扩展名>`。

| IdentityScope | 恢复与去重策略 |
| --- | --- |
| STABLE | 可在相同来源上重连恢复，保留通用旧插件行为 |
| DEVICE_ONLY | GX85 保持按设备恢复，无法保证准确识别换卡 |
| SESSION | Sony 和 ezShare 把会话摘要写入 storage，不落盘明文令牌。同一会话内去重，断开后需要重新选片，不标记永久已下载。重连时回收同插件已失效会话的临时输出和记录 |

**迁移建议**。保留旧文件和目录，新增来源键与发布 URI 的映射。只有来源、代际、格式和已有文件都可核实时才自动关联。无法核实的旧记录保留待确认，避免跨卡误跳过。此迁移尚未落地。

## 导入任务与持久化

[ImportJournal](../camera-core/src/main/kotlin/camferry/ImportJournal.kt) 在 `noBackupFilesDir/imports/<digest>.job` 保存每个原件的 ImportRecord。写临时文件、同步文件描述符，再原子替换。读取按来源过滤，并重新计算文件名。会话令牌、密码和临时网络地址留在内存。

| 字段 | 恢复时的用途 |
| --- | --- |
| resource、format、name、label、itemId | 重建资源请求、目标文件名、展示和队列标识 |
| size | 预期字节数，未知时磁盘值为 -1 |
| camera | 兼容旧记录。true 触发 GX85 网络预检。所有任务均经绑定的 Session 读取 |
| pending、tree | 已登记的临时输出 URI 和文档树标志，供回收检查 |
| written | 默认 -1，文档树写完后记录字节数，供恢复判断。下载中不按块更新 |

磁盘顺序为键的七个字符串、format、name、label、itemId、pending（均用 writeUTF），随后为 size(Long)、camera(Boolean)、tree(Boolean)、written(Long)。当前记录没有版本头。未来变更需要保留旧读取器和跨版本恢复样例，不能直接按数据类声明顺序重排。

| 阶段 | [DownloadRepository](../app/src/main/java/com/kitsch/gx85sync/data/DownloadRepository.kt) 的行为 | 中断后的边界 |
| --- | --- | --- |
| 入队 | 服务处理队列时先写任务，再准备原件 | 只在内存排队、尚未写入的任务没有恢复保证 |
| 写入 | 登记临时输出，流式写入并报告当前字节数 | 重连同一来源后检查已登记输出，清理未完成项，从零重读 |
| 校验 | 检查文件头，实际长度必须满足所有已知的预期长度和响应长度 | 未知长度不作为零处理，可跨会话恢复的任务在校验失败时保留 |
| 发布 | 保存成功进入 SAVED 后删除任务 | 发布与删除任务分属两次操作，重新执行前需检查已有结果 |

[存储实现](../app/src/main/java/com/kitsch/gx85sync/data/MediaStoreWriter.kt) 在 API 29 及以上使用 MediaStore 待发布状态，旧系统使用隐藏临时文件。RAW 可走下载目录或用户指定的文档树，后者需要持续有效的 URI 授权。恢复只处理任务关联的输出，不能按同名批量清理系统相册。

## 回归样例与能力边界

- [实机恢复记录](../camera-core/src/test/resources/gx85/recovery.csv)中，1730738 在 4,156,499 字节处中断，1730737 在 2,299,746 字节处超时。最终两项分别验证为 19,763,200 字节。回归时应分别核对两条任务、最终长度和残留文件。
- [通知与后台下载实测](gx85-notifications-2026-12-12.md)中的 SHA-256 来自测试对照。生产下载按文件头和可用长度判断。
- [SyncJournal](../camera-core/src/main/kotlin/camferry/SyncJournal.kt) 是增量发现原型。Scope 按 source、query、tokenVersion 隔离，discover 校验来源与原件角色、按键去重，再以旧检查点为条件提交新任务和检查点。列表游标不能用作持久检查点。当前 Android 手动导入未接入自动增量调度。
- 范围校验函数 resumeStart 对 200 返回零，对 206 要求代际相同且起点吻合。当前通用 open 只接受 offset 为零。断线恢复按文件重试。
