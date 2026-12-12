# 本地相册（JPG + RAW/RW2 查看）技术调研与设计说明

> 适用项目：`GX85Sync`（Kotlin + Jetpack Compose，minSdk 29，compileSdk/targetSdk 36）  
> 文档状态：初稿（功能一：本地相册与 JPG/RAW 查看）

---

## 1. 背景与现状分析

当前 `GX85Sync` 已实现：
- 通过 SSDP + DLNA + `accctrl` 连接 Panasonic LUMIX GX85 并浏览相机内照片（`AlbumScreen`）。
- 支持按 `DownloadFormat`（`JPG`、`RW2`、`JPG+RW2`）下载原图到本地（`MediaStoreWriter`）。
- 文件落盘位置分布在 3 处：
  1. **JPG**：`MediaStore.Images` → `Pictures/GX85Sync/GX85_<id>.JPG`
  2. **RW2（默认）**：优先 `MediaStore.Images` → `Pictures/GX85Sync/GX85_<id>.RW2`；若 ROM 拒绝 `image/x-panasonic-rw2`，则回退 `MediaStore.Downloads` → `Downloads/GX85Sync/GX85_<id>.RW2`
  3. **RW2（自定义目录）**：用户通过 SAF 选择的 `rawTreeUri` 目录

**现有痛点**：
- 下载完成后无法在 App 内直接离线回看已同步的照片，必须切到系统相册或文件管理器。
- 大多数 Android 系统相册（如 ColorOS、MIUI 等）对松下 `.RW2` 支持不完整：要么不显示、要么显示灰块、要么无法区分 `JPG+RW2` 成对文件，也难以查看 EXIF 与一键调用 Lightroom/Snapseed 后期。

**设计目标**：
在 `GX85Sync` 中新增**本地相册（Gallery）**功能，离线状态下即可流畅浏览、筛选、全屏缩放查看已下载的 **JPG** 与 **RAW（.RW2）** 照片，查看 EXIF 拍摄参数，并支持分享/外部编辑器打开与删除。

---

## 2. 技术调研

### 2.1 数据源与 Android 存储权限调研

由于 `GX85Sync` 的文件可能分散在 MediaStore 与 SAF 目录中，本地相册需要统一聚合以下 3 个来源：

| 来源 | 查询方式 | 说明 |
| --- | --- | --- |
| `Pictures/GX85Sync` | `ContentResolver.query(MediaStore.Images.Media.EXTERNAL_CONTENT_URI)` | 过滤 `RELATIVE_PATH LIKE 'Pictures/GX85Sync%'` 且 `IS_PENDING = 0` |
| `Downloads/GX85Sync` | `ContentResolver.query(MediaStore.Downloads.EXTERNAL_CONTENT_URI)` | 过滤 `RELATIVE_PATH LIKE 'Download/GX85Sync%'` 且文件名以 `.rw2` 结尾 |
| 自定义 SAF 目录 (`rawTreeUri`) | `DocumentsContract.buildChildDocumentsUriUsingTree()` | 仅当 `SettingsStore` 中配置了有效且仍有持久化读权限的 `rawTreeUri` 时扫描 |

**权限边界（API 29–36）**：
- 本 App 自己写入 MediaStore 的文件默认可读，但若用户卸载重装或从外部拷入同目录照片，则需要读取权限：
  - Android 13+（API 33+）：`READ_MEDIA_IMAGES`（可选适配 Android 14+ 部分授权 `READ_MEDIA_VISUAL_USER_SELECTED`）
  - Android 10–12（API 29–32）：`READ_EXTERNAL_STORAGE`
- SAF 自定义目录依赖已持久化的 `FLAG_GRANT_READ_URI_PERMISSION | FLAG_GRANT_WRITE_URI_PERMISSION`，扫描前需校验 `persistedUriPermissions`，失效时在 UI 给出“重新授权目录”引导。

---

### 2.2 Panasonic `.RW2`（RAW）解码与显示方案对比

这是本功能最核心的技术选型。Panasonic `.RW2` 是基于 TIFF 结构的专有 RAW 格式（文件头为 `49 49 55 00`，即 Little-Endian + Magic `0x0055`），内部除了传感器原始 Bayer 数据外，还包含一个标准的 **内嵌 JPEG 预览图（Tag `0x002E` / `JpgFromRaw`）**。

#### 方案对比

| 维度 | 方案 A：提取 RW2 内嵌 JPEG 预览（推荐 MVP） | 方案 B：系统原生 `ImageDecoder` / `BitmapFactory` | 方案 C：集成 NDK `LibRaw` 真 RAW 解码 |
| --- | --- | --- | --- |
| **兼容性** | 极高（所有松下 RW2 均含 `0x002E` 内嵌 JPEG，不依赖 ROM） | 差（不同 Android ROM 对 RW2 支持参差不齐，ColorOS 常失败） | 极高（支持全系相机 RAW） |
| **解码速度** | **极快（10–30ms）**，仅读取文件头与预览段 | 慢且不可控（300ms–2s） | 较慢（单张 16MP 约 0.8–2.5s） |
| **内存占用** | 低（与普通 JPEG 一致） | 高（易 OOM） | 高（需要独立原生内存与降采样） |
| **画质** | 高清预览（GX85 内嵌 JPEG 通常为 1920×1440，手机屏完全够用） | 视系统实现而定 | 传感器 100% 原始解析（支持 1:1 放大看噪点/细节） |
| **APK 体积与维护** | **0 额外体积**，纯 Kotlin 实现，易单测 | 0 额外体积 | 增加 2–5MB `.so`，需维护 NDK/CMake 编译链 |

#### 结论与推荐策略
采用 **“方案 A 为主 + 方案 B 兜底 + 预留方案 C 扩展接口”** 的分层解码架构：
1. **第一阶段（MVP，强烈推荐）**：
   - 编写纯 Kotlin 的 `Rw2PreviewExtractor`，解析 Panasonic RW2 的 IFD0，直接定位 Tag `0x002E`（`JpgFromRaw`）的 offset 与 length，流式/随机读取出内嵌 JPEG 字节流。
   - 若极少数非标准 RW2 未找到 `0x002E`，降级扫描 JPEG SOI/EOI（`FF D8 FF` … `FF D9`）或回退到 `ImageDecoder`。
   - 将其封装为 **Coil 自定义 `Decoder`**（项目已引入 `io.coil-kt:coil-compose:2.7.0`），天然复用 Coil 的内存缓存、磁盘缓存与列表滚动取消机制。
2. **第二阶段（可选增强）**：
   - 在详情页提供“解码原始 RAW（1:1 细节）”按钮，按需引入 `LibRaw` JNI 进行真 Demosaic 解码。

---

### 2.3 JPG + RAW 成对聚合与命名规则

现有 `MediaItem.displayNameForId` 生成的文件名规范为：
- `GX85_<id>.JPG`
- `GX85_<id>.RW2`

如果用户在相机上使用 `RAW+JPG` 拍摄并全部下载，本地会有同名不同后缀的两个文件。
- **聚合策略**：按文件基名（去掉扩展名，忽略大小写，如 `GX85_1010023`）归组为一条 `LocalPhotoGroup`：
  - 网格列表中只展示 **1 张卡片**，右上角显示格式角标：`JPG`、`RAW` 或 `JPG+RAW`。
  - 缩略图优先加载 JPG（更省电/更直接）；若只有 RAW，则通过 `Rw2CoilDecoder` 加载内嵌预览。
  - 进入全屏看图页后，若该组同时存在 JPG 与 RAW，顶部提供 **`JPG` / `RAW` 快速切换开关**，方便对比或分别分享/删除。

---

### 2.4 EXIF 元数据读取调研

项目已引入 `androidx.exifinterface:exifinterface:1.3.7`：
- 对 **JPG**：`ExifInterface` 可直接读取拍摄时间、机型、镜头、光圈（`FNumber`）、快门（`ExposureTime`）、ISO（`PhotographicSensitivity`）、焦距（`FocalLength`）、分辨率与旋转方向（`Orientation`）。
- 对 **RW2**：`androidx.exifinterface` 1.3.x 已支持读取 Panasonic RW2 的基础 EXIF 标签（`MIME_TYPE_RW2`）；若某些标签缺失，可从 `Rw2PreviewExtractor` 提取出的内嵌 JPEG 中补充读取。

---

## 3. 功能与架构设计说明

### 3.1 信息架构与导航

在 `AppNav.kt` 中新增本地相册路由，并在首页（`ConnectScreen`）提供明显入口（无需连接相机即可进入）：
- `connect` → 新增「本地相册」卡片/按钮
- `gallery` → 本地相册网格页（`GalleryScreen`）
- `viewer/{groupKey}` → 全屏看图页（`PhotoViewerScreen`）

### 3.2 核心数据模型

```kotlin
enum class GalleryFilter(val label: String) {
    ALL("全部"),
    JPG_ONLY("JPG"),
    RAW_ONLY("RAW"),
    PAIRED("JPG+RAW"),
}

data class LocalMediaFile(
    val uri: Uri,
    val displayName: String,
    val type: DownloadFileType, // JPG or RW2
    val sizeBytes: Long,
    val dateTakenMillis: Long?,
    val dateModifiedMillis: Long,
    val sourceLabel: String, // "Pictures/GX85Sync" / "Downloads/GX85Sync" / "自定义目录"
    val isDocumentTree: Boolean,
)

data class LocalPhotoGroup(
    val key: String, // 基名，如 "GX85_1010023"
    val jpg: LocalMediaFile?,
    val raw: LocalMediaFile?,
    val primaryDateMillis: Long,
) {
    val hasJpg: Boolean get() = jpg != null
    val hasRaw: Boolean get() = raw != null
    val formatBadge: String
        get() = when {
            hasJpg && hasRaw -> "JPG+RAW"
            hasJpg -> "JPG"
            else -> "RAW"
        }
}

data class PhotoExifInfo(
    val cameraModel: String?,
    val lensModel: String?,
    val dateTaken: String?,
    val resolution: String?,
    val aperture: String?,      // 如 f/2.8
    val shutterSpeed: String?,  // 如 1/250s
    val iso: String?,           // 如 ISO 200
    val focalLength: String?,   // 如 25mm
    val fileSizeText: String,
    val sourceLabel: String,
)
```

### 3.3 模块与目录划分

遵循现有 `GX85Sync` 的分包风格（`data/`、`ui/`、`core/`）：

```text
app/src/main/java/com/kitsch/gx85sync/
├── media/
│   ├── Rw2PreviewExtractor.kt   # 纯 Kotlin 解析 RW2 IFD0 提取 Tag 0x002E 内嵌 JPEG
│   ├── Rw2CoilDecoder.kt        # Coil Decoder，自动识别 .rw2 / image/x-panasonic-rw2
│   └── ExifReader.kt            # 统一读取 JPG / RW2 的 EXIF 信息
├── data/
│   └── LocalGalleryRepository.kt # 聚合 MediaStore(Images/Downloads) + SAF 目录并按基名归组
└── ui/
    └── gallery/
        ├── GalleryViewModel.kt   # 状态管理、筛选、刷新、删除
        ├── GalleryScreen.kt      # 网格列表、日期分组/倒序、格式筛选 Chip、空状态与权限引导
        └── PhotoViewerScreen.kt  # HorizontalPager 左右切换、双指缩放/双击放大、JPG/RAW 切换、EXIF 抽屉、分享/外部打开/删除
```

### 3.4 关键交互设计

1. **相册网格页（`GalleryScreen`）**
   - **顶部栏**：标题“本地相册” + 照片数量统计 + 刷新按钮。
   - **筛选条**：`全部` / `JPG` / `RAW` / `JPG+RAW` 四个 FilterChip。
   - **网格布局**：3 列正方形缩略图（`LazyVerticalGrid`），按拍摄时间倒序排列；每张图右上角显示半透明格式角标（`RAW` / `JPG+RAW`）。
   - **空状态**：未下载照片时提示“还没有已同步的照片”，提供快捷返回连接相机按钮；若 SAF 权限失效，顶部显示轻量提示条。

2. **全屏看图页（`PhotoViewerScreen`）**
   - **沉浸式浏览**：黑色背景，`HorizontalPager` 左右滑切照片；单击画面隐藏/显示顶部和底部操作栏。
   - **缩放手势**：支持双指捏合缩放（1x–5x）、双击在 1x / 2.5x 间切换、放大后单指拖动；1x 状态下允许 `HorizontalPager` 正常左右翻页。
   - **JPG / RAW 切换**：当照片为 `JPG+RAW` 时，顶部显示分段切换按钮（`JPG` | `RAW`），切换后下方文件大小、路径与分享/删除目标随之切换。
   - **底部操作栏**：
     - **信息（EXIF）**：弹出 `ModalBottomSheet` 展示拍摄参数、分辨率、文件大小与存储路径。
     - **分享 / 编辑**：通过 `Intent.ACTION_SEND` 或 `Intent.ACTION_VIEW`（带 `FLAG_GRANT_READ_URI_PERMISSION`）将当前 JPG 或 RW2 交给 Lightroom、Snapseed、系统相册等外部应用。
     - **删除**：弹出确认框；若为 `JPG+RAW` 可选择“仅删当前格式”或“同时删除 JPG 和 RAW”。（Android 11+ 删除非本 App 创建的 MediaStore 文件时通过 `MediaStore.createDeleteRequest` 处理）。

---

## 4. 性能、内存与边界情况

1. **Coil 缓存与缩略图尺寸**：
   - `Rw2CoilDecoder` 在提取出内嵌 JPEG 后，结合 Coil 传入的 `Options.size` 使用 `BitmapFactory.Options.inSampleSize` 按需降采样，避免列表页直接解码 1920×1440 全尺寸导致内存抖动。
   - 启用 Coil 磁盘缓存，二次打开相册直接命中缓存，无需重复解析 `.RW2`。
2. **后台线程与取消**：
   - `LocalGalleryRepository.loadAll()` 运行在 `Dispatchers.IO`，MediaStore 与 SAF 查询并行执行后合并排序。
3. **异常与降级**：
   - 若 `.RW2` 损坏或未找到内嵌 JPEG：显示明确的 RAW 占位图与“无法预览，可点击外部应用打开”提示，不崩溃。
   - 若用户刚下载完新照片返回相册：提供下拉刷新/自动监听 `DownloadRepository` 完成事件刷新列表。

---

## 5. 分阶段实施计划

- **Phase 1（核心可用 MVP）**
  1. 实现 `Rw2PreviewExtractor`（含单元测试，验证真实 GX85 `.RW2` 头部解析）与 `Rw2CoilDecoder`。
  2. 实现 `LocalGalleryRepository`（聚合 MediaStore + SAF，按基名合并 `JPG+RAW`）。
  3. 实现 `GalleryScreen`（3 列网格 + 格式筛选 + 权限引导）与 `PhotoViewerScreen`（左右滑动 + 缩放 + JPG/RAW 切换 + EXIF 面板 + 分享/删除）。
  4. 接入 `AppNav` 与 `ConnectScreen` 入口。
- **Phase 2（体验增强，按需）**
  - 按拍摄日期分组吸顶标题（如 `2026年12月1日`）。
  - 批量选择分享/删除。
  - 在线相机相册（`AlbumScreen`）也复用全屏预览组件（基于 `CAM_LRGTN`）。
  - 可选集成 `LibRaw` JNI 实现真 RAW 1:1 解码模式。
