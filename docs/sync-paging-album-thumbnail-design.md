# GX85Sync 新功能设计说明与竞品调研：分页双视图同步、离线相册与缩略图加速

> 适用项目：`GX85Sync`（Kotlin + Jetpack Compose，minSdk 29，compileSdk/targetSdk 36）  
> 关联文档：[本地相册（JPG + RAW/RW2 查看）技术调研与设计说明](./gallery-jpg-raw-design.md)  
> 文档内容：
> 1. 竞品调研：`ImageApp` 与 `ConnectSync` 的分页与缩略图加载机制
> 2. 现状诊断：`GX85Sync` 缩略图显示慢的根因与优化方案
> 3. 功能一设计：相机同步页（分页每页 ~10 张 + 宫格/列表双视图 + 快速刷新）
> 4. 功能二设计：离线本地相册（不连相机 + 分页 + JPG/RAW 查看）
> 5. 实施优先级与改造清单

---

## 一、竞品调研：`ImageApp` 与 `ConnectSync` 如何处理缩略图与分页

通过反编译分析工作区内的两个参考应用——松下官方 `ImageApp.apk`（`jadx_out`）与第三方 `ConnectSync-0.0.7.apk`（Flutter，`analysis/connectsync_libapp_strings.txt`），总结其核心策略如下：

### 1.1 Panasonic `ImageApp`（官方原生 Android）

| 维度 | 实现机制（反编译定位） | 对 GX85Sync 的启示 |
| --- | --- | --- |
| **分页策略** | `p007b2.c.z()`：UPnP `BrowseDirectChildren` **按每页 15 张**请求（`startIdx = (index / 15) * 15`，`requestNum = min(15, total - startIdx)`），初始只拉 `0..14`；列表先用 `TotalMatches` 创建占位符，滚到哪页拉哪页。 | **不要一次性 `browseAll()` 拉完整张 SD 卡**；改为按页拉取，首屏秒出。 |
| **并发控制** | `p007b2.c$b$b.run()`：所有相机 HTTP 请求都加了双层同步锁（全局锁 `W1.l.a()` + 浏览器锁 `f8881u`），**对相机有效并发 = 1**；缩略图、UPnP Browse、CGI 命令严格串行，绝不同时冲击相机弱 HTTP 栈。 | GX85 嵌入式 HTTP 服务（端口 `50001`）抗并发极弱，**必须将对相机的并发连接压低到 1~2**。 |
| **连接复用** | `N1.n` / `N1.g` 使用 `HttpURLConnection`，读完流后不主动 `disconnect()`，依赖 Android 默认 HTTP/1.1 Keep-Alive 复用连接；同时读取 `X-ROTATE_INFO`、`X-REC_DATE_TIME` 头。 | 复用连接可省去大量 TCP 握手耗时，但需注意相机超时断连时的重试与短超时配置。 |
| **滚动防抖与取消** | `C0996t$c.b()`：每 500ms 采样一次可见区间，连续两次相同才触发加载；缩略图队列有上限（`screenTileCapacity`），超限时 `queue.remove(0)` **直接丢弃滚出屏幕的旧请求**。 | 快速滑动或翻页时应取消/丢弃不可见项的缩略图请求，优先加载当前页。 |
| **缓存策略** | **仅内存缓存（无磁盘缓存）**，但采用**按索引距离淘汰**（淘汰 `abs(cachedIndex - currentIndex)` 最远的项），保证当前浏览位置附近不反复重载。 | 结合磁盘缓存会比 ImageApp 体验更好（重进 App 或断连后再连无需重下缩略图）。 |
| **RAW/JPG 缩略图** | 不在客户端解码 `.RW2`，统一从 DIDL-Lite 取 `CAM_TN`（小图 `/DT...`）用于网格、`CAM_LRGTN`（大图 `/DL...`）用于全屏预览；全屏时先瞬显 `CAM_TN` 再异步替换 `CAM_LRGTN`。 | 相机端直接用 `CAM_TN`（约几 KB~十几 KB），本地离线才需要提取 RW2 内嵌 JPEG。 |
| **快速刷新** | 单张刷新 `p007b2.c.B()` 仅 `RequestedCount = 1` 替换该项；新增照片时增量追加占位符，不推倒重来。 | 刷新时只拉第一页对比差异，不必清空整页重新扫描。 |

### 1.2 `ConnectSync`（第三方 Flutter 应用 `com.dakiniwind.lumix_sync_pro`）

| 维度 | 实现机制（反编译与字符串定位） | 对 GX85Sync 的启示 |
| --- | --- | --- |
| **磁盘缓存** | 在本地建立专用 `/thumbnail_cache` 目录，并提供 `thumbnail_cache_max_size_mb` 容量上限控制，避免反复向相机请求缩略图。 | **开启本地磁盘缓存**（按 `itemId` 或文件名作为稳定 Cache Key，忽略相机端不规范的 HTTP 缓存头）。 |
| **解码加速** | 通过原生 Platform Channel `com.dakiniwind.lumix_sync_pro/jpeg_decoder` 将 JPEG 解码下沉到原生层，减少主线程卡顿。 | GX85Sync 是原生 Kotlin + Coil，只需配置合适的解码尺寸（`Size(240, 240)`）与 `Bitmap.Config.RGB_565` 即可极速解码。 |
| **协议与格式** | 同样使用 UPnP `ContentDirectory:1#Browse`（`StartingIndex` / `RequestedCount` + `X_FromCP=LumixLink2.0`），解析 `PANASONIC.COM_PN` 区分 `CAM_TN` / `CAM_LRGTN` / `RAW (.RW2)`。 | 与 GX85Sync 现有协议栈完全一致，可直接复用 `DlnaClient` 与 `DidlParser`。 |

---

## 二、`GX85Sync` 缩略图显示慢的根因诊断与优化方案

### 2.1 现有代码的 5 个核心瓶颈

1. **全量拉取阻塞首屏**（`DlnaClient.kt:44-67`、`AlbumViewModel.kt:136-162`）：
   - `browseAll()` 会循环拉完整张 SD 卡所有分页（每页 50 张 + `delay(30)` + 两次 DOM XML 解析），全部拉完才更新 UI。SD 卡有 500~2000 张照片时，首屏等待时间极长。
2. **Coil 使用默认 `ImageLoader`，并发过高打垮相机 HTTP 服务**（`Gx85SyncApp.kt`、`AlbumScreen.kt:469-508`）：
   - 项目未自定义 `ImageLoaderFactory`，Coil 默认 `OkHttpClient` 的 `maxRequestsPerHost = 5`。
   - 5 个并发请求同时打向 `192.168.54.1:50001`（GX85 嵌入式单线程/弱并发 HTTP 服务），极易触发排队阻塞、TCP 丢包、超时重试，反而比串行慢数倍。
3. **默认 `respectCacheHeaders = true` 导致磁盘缓存形同虚设**：
   - 相机 HTTP 响应通常不带标准 `Cache-Control` 或带 `no-cache`，Coil 默认遵循响应头，导致缩略图**不会落盘缓存**，每次滚动或重新进入都要重新走相机 Wi-Fi 下载。
4. **下载队列与缩略图抢占相机带宽/连接**：
   - `DownloadRepository` 用 `Http.downloadClient` 下载原图（单张 JPG 5~10MB / RW2 20MB），同时 Coil 的另一个 `OkHttpClient` 仍在并发拉缩略图，导致缩略图被原图流饿死或超时。
5. **N+1 次 `MediaStore` 查询拖慢状态刷新**（`AlbumViewModel.kt:101-125`）：
   - 每次 `downloadedIds` 变化（每下载完 1 张图）都会对所有已下载 ID 逐个执行 `mediaStore.findByName(...)`，产生大量重复的 `ContentResolver.query`。

### 2.2 缩略图专项优化方案（立即可落地）

1. **在 `Gx85SyncApp` 中实现 `ImageLoaderFactory`，定制相机专用 `ImageLoader`**：
   - **限制单主机并发**：专用 `OkHttpClient` 设置 `Dispatcher().apply { maxRequests = 2; maxRequestsPerHost = 1 }`（或 `2`，建议实测 1 与 2，参考 ImageApp 串行策略优先用 `1` 或 `2`）。
   - **强制启用磁盘与内存缓存**：`respectCacheHeaders(false)`，配置 `DiskCache`（如 `cacheDir/thumb_cache`，上限 `100 MB`）和 `MemoryCache`（可用内存的 `20%`）。
   - **稳定 Cache Key**：对相机缩略图使用 `diskCacheKey("cam_tn_${item.id}")` 与 `memoryCacheKey("cam_tn_${item.id}")`，避免因相机 IP 变化导致缓存失效。
   - **限制解码尺寸与像素格式**：列表/宫格缩略图显式指定 `size(256, 256)`、`allowRgb565(true)`、`crossfade(120)`，内存减半且解码更快。
   - **统一 User-Agent 与合理超时**：复用 `Http.UA_DOWNLOAD`，`connectTimeout(5s)`、`readTimeout(8s)`。
2. **下载期间缩略图让路 / 错峰**：
   - 正在批量下载原图时，降低或暂停非当前页的预加载，优先保证当前可见页缩略图与原图下载稳定。
3. **批量查询 `MediaStore` 消除 N+1**：
   - 将 `AlbumViewModel` 中的逐个 `findByName` 改为一次 `ContentResolver.query` 扫描 `Pictures/GX85Sync` 并构建 `Map<String, Uri>`，下载完成时增量插入该 Map。
4. **已下载照片优先走本地缩略图**：
   - 已同步到本地的 JPG 优先加载本地 `savedUri`（带 `size(256, 256)` 限制），零 Wi-Fi 消耗。

---

## 三、功能一设计：相机同步页（分页 ~10 张 + 宫格/列表双视图 + 快速刷新）

### 3.1 设计目标
改造现有 `AlbumScreen`（相机同步页），从“全量拉取 + 单一列表”升级为：
- **按页加载（每页约 10 张）**：首屏 1 秒内出图，支持「上一页 / 下一页 / 页码跳转」或「分页条 + 快捷翻页」，减少单次网络与缩略图并发压力。
- **宫格（Grid）与列表（List）一键切换**：共用同一套分页数据、筛选条件、多选状态与同步下载队列。
- **快速刷新**：无需全量扫描 SD 卡，快速检测相机新拍照片并刷新当前页。

### 3.2 分页大小与协议交互设计

- **每页数量（`PAGE_SIZE`）**：
  - 推荐默认 **10 张/页**（列表视图一屏约 7~8 行，翻页节奏清晰；宫格视图 2 列正好 5 行、3 列可设为 9 或 12 张，或在设置中允许 10 / 12 切换，默认 **10**）。
- **相机侧排序与分页边界**：
  - 松下 GX85 的 UPnP `Browse` 默认按拍摄顺序返回（旧→新，或支持 `X_Order` 倒序；需在 `DlnaClient.browsePage(startIndex, count)` 中封装）。
  - **关键点**：先调用一次轻量 `Browse(StartingIndex = 0, RequestedCount = 1)` 获取 `TotalMatches`（总照片数 `totalCount`）。
  - 若要**最新照片排在第 1 页**（最符合拍照即同步的直觉）：
    - 总页数 `totalPages = ceil(totalCount / pageSize)`
    - 第 `p` 页（从 1 开始）对应的相机倒序区间为：
      - `endExclusive = totalCount - (p - 1) * pageSize`
      - `startIndex = max(0, endExclusive - pageSize)`
      - `requestCount = endExclusive - startIndex`
    - 取回后在客户端按 `sortKey` 倒序排列展示。这样**无论 SD 卡有 100 张还是 3000 张，第 1 页永远只需 1 次 HTTP 请求（10 张）**！
- **页内内存缓存**：
  - `AlbumViewModel` 维护 `pageCache: Map<Int, List<MediaItem>>`，切回已浏览过的页码直接瞬显，不重复请求 `CDS_control`。

### 3.3 宫格 / 列表双视图与同步结合

- **顶部工具栏**：
  - 视图切换图标按钮：`GridView`（2~3 列宫格） ↔ `ViewList`（详细信息列表），偏好持久化到 `SettingsStore`。
  - **快速刷新按钮**（带旋转动画）+ 下拉刷新（`PullToRefreshBox`）。
  - 格式筛选/下载格式标识（`JPG` / `RW2` / `JPG+RW2`）与「一键同步本页 / 同步未下载」入口。
- **宫格视图（Grid）**：
  - 2 列或 3 列等宽正方形卡片，展示 `CAM_TN` 缩略图。
  - 右上角：格式角标（`JPG` / `RAW` / `JPG+RAW`）与已同步勾号（绿色对勾）。
  - 左上角：多选 Checkbox（支持点击进入多选或长按进入多选）。
  - 底部浮层：精简文件名/序号 + 同步进度条（下载中时显示）。
- **列表视图（List）**：
  - 左侧 `64.dp` 缩略图 + 右侧详细信息（文件名、拍摄时间、格式、文件大小、同步状态/进度）+ 单张同步按钮。
- **底部固定分页与同步操作栏**：
  - 上一行（选中态时显示）：`已选 N 张` | `同步选中` | `全选本页` | `取消`
  - 下一行（分页控制条）：`[上一页]` `第 1 / 42 页 (共 418 张)` `[下一页]`（点击页码可弹出快速跳页弹窗）。

### 3.4 快速刷新机制

1. **轻量探测**：点击刷新时，先发起 `Browse(0, 1)` 获取最新 `newTotalCount`。
2. **快速路径**：
   - 若 `newTotalCount == oldTotalCount` 且当前在第 1 页：仅重新拉取当前页 10 张，对比 ID 集合无变化则直接提示「已是最新」（耗时 < 300ms）。
   - 若 `newTotalCount > oldTotalCount`：计算出新增张数 `delta`，清空受影响的 `pageCache`，直接拉取最新第 1 页（10 张），并弹出轻量提示「发现 +N 张新照片」。
   - 若 `newTotalCount < oldTotalCount`（相机端删了图）：清空 `pageCache` 并回到第 1 页。
3. **不丢弃缩略图缓存**：刷新只更新列表元数据，已缓存在磁盘的 `cam_tn_<id>` 缩略图直接秒出。

### 3.5 同步页直接看大图（渐进式预览）

在相机同步页（无论是宫格还是列表视图），点击单张照片可直接进入**相机大图预览弹窗/全屏页**（区别于多选模式：普通点击看大图，长按或点右上角勾选框进入多选）：

- **渐进式两段加载（借鉴 `ImageApp` `ImageFlipper` 策略）**：
  1. **0ms 瞬显占位**：打开大图时，优先复用内存/磁盘中已有的 `CAM_TN` 小缩略图（`cam_tn_<id>`）作为 `placeholder`，避免黑屏等待。
  2. **异步替换为高清预览图**：
     - 若该照片**已同步到本地**（`savedUri != null`）：直接加载本地原图（离线零流量、最清晰）。
     - 若**未同步到本地**：优先请求相机提供的 `CAM_LRGTN` 大缩略图（如 `/DL1730687.JPG`，通常 1920×1440，仅几百 KB，对 JPG 和 RAW 均可用，无需拉 20MB 原图）；若无 `CAM_LRGTN` 且为 JPG，再回退到原图 URL。
     - 同样开启磁盘缓存（`diskCacheKey("cam_lrgtn_${item.id}")`），重复查看秒开。
- **交互与同步联动**：
  - 支持左右滑动切换当前页照片、双指缩放与双击放大。
  - 顶部显示文件名、格式标签（`JPG` / `RAW` / `JPG+RAW`）与同步状态。
  - 底部提供**「立即同步此张」**按钮（支持按当前格式设置下载，显示实时下载进度，下载完成后自动标记已同步并切换为本地高清图）。
  - 退出大图时自动取消未完成的大图请求，不阻塞列表页缩略图加载。

---

## 四、功能二设计：离线本地相册（不连接相机 + 分页 + JPG/RAW）

本功能基于现有 [gallery-jpg-raw-design.md](./gallery-jpg-raw-design.md) 的聚合与 RW2 解码方案，**补充「离线独立入口 + 分页浏览 + 宫格/列表双视图」设计**，使其与功能一保持一致的交互体验。

### 4.1 离线入口与导航

- **无需连接相机即可进入**：
  - 在首页 `ConnectScreen` 顶部/显著位置提供「**已同步相册**」入口卡片（显示本地已同步照片总数、JPG/RAW 数量），或在主界面采用底部双 Tab（`相机同步` / `本地相册`）。
  - 即使手机未连相机 Wi-Fi、处于飞行模式或日常 5G/Wi-Fi 环境下，均可随时打开浏览。

### 4.2 数据聚合与分页机制

- **三源聚合**（复用 `LocalGalleryRepository` 设计）：
  1. `MediaStore.Images` → `Pictures/GX85Sync`（JPG 与部分 ROM 支持的 RW2）
  2. `MediaStore.Downloads` → `Download/GX85Sync`（回落保存的 RW2）
  3. 自定义 SAF 目录 `rawTreeUri`（用户指定的 RAW 目录）
- **JPG + RAW 成对归组**：
  - 按文件基名 `GX85_<id>` 归组为 `LocalPhotoGroup(key, jpg, raw, primaryDateMillis)`。
  - 顶部筛选 Chip：`全部` / `JPG` / `RAW` / `JPG+RAW`。
- **本地分页（每页 10~12 张）**：
  - 扫描聚合后按 `primaryDateMillis` 倒序生成索引列表 `allGroups`（纯元数据，几千条仅占几百 KB，扫描耗时 < 100ms）。
  - UI 按 `pageSize = 10`（或 12）切片展示当前页 `currentPageGroups`，提供与相机同步页一致的：
    - **分页条**（上一页 / 页码 / 下一页 / 跳页）
    - **宫格 / 列表双视图切换**
    - **快速刷新**（重新扫描本地存储并更新列表）

### 4.3 JPG 与 RAW（.RW2）查看体验

- **缩略图极速渲染**：
  - 含 JPG 的组：直接加载本地 JPG，指定 `size(256, 256)`。
  - 纯 RAW（`.RW2`）的组：通过自定义 `Rw2CoilDecoder` 解析 IFD0 Tag `0x002E`（`JpgFromRaw`）提取内嵌 JPEG（10~30ms），并写入 Coil 磁盘缓存，二次打开零解析耗时。
- **全屏看图页（`PhotoViewerScreen`）**：
  - 支持双指缩放、双击放大、左右滑动切换。
  - 若当前照片为 `JPG+RAW` 成对文件，顶部提供 **`JPG` / `RAW` 切换胶囊**，可分别查看与对比。
  - 底部提供：EXIF 拍摄参数面板（光圈/快门/ISO/焦距/机型/文件大小）、系统分享/发送到 Lightroom 等后期 App、删除（支持单删 JPG、单删 RAW 或同时删除）。

---

## 五、模块与文件改造清单（实施路线）

| 阶段 | 目标 | 涉及文件（`GX85Sync/app/src/main/java/com/kitsch/gx85sync/`） |
| --- | --- | --- |
| **P0：缩略图加速** | 自定义 Coil `ImageLoader`（单主机并发 1~2、磁盘缓存、`respectCacheHeaders(false)`、256px 降采样）+ 批量 MediaStore 查询 | `Gx85SyncApp.kt`、`net/Http.kt`、`ui/album/AlbumScreen.kt`、`ui/album/AlbumViewModel.kt`、`data/MediaStoreWriter.kt` |
| **P1：相机同步分页 + 双视图 + 快速刷新 + 大图预览** | `DlnaClient` 按页倒序拉取（每页 10 张）、页缓存、快速刷新、宫格/列表切换、底部分页栏、渐进式大图预览（`CAM_TN`→`CAM_LRGTN`） | `protocol/DlnaClient.kt`、`data/CameraRepository.kt`、`data/SettingsStore.kt`、`ui/album/AlbumViewModel.kt`、`ui/album/AlbumScreen.kt` |
| **P2：离线本地相册（分页 + JPG/RAW）** | 三源聚合、RW2 内嵌 JPEG 解码器（`Rw2PreviewExtractor` + `Rw2CoilDecoder`）、离线分页双视图、全屏看图与 EXIF | `data/LocalGalleryRepository.kt`（新增）、`data/Rw2PreviewExtractor.kt`（新增）、`ui/gallery/GalleryScreen.kt`（新增）、`ui/gallery/PhotoViewerScreen.kt`（新增）、`ui/AppNav.kt`、`ui/connect/ConnectScreen.kt` |
