package com.kitsch.gx85sync.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.foundation.pager.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.*
import coil.compose.AsyncImage
import coil.imageLoader
import coil.memory.MemoryCache
import com.kitsch.gx85sync.platform.SessionPreview
import coil.request.ImageRequest
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.ui.components.*
import kotlinx.coroutines.launch
import net.engawapg.lib.zoomable.*

@Composable
private fun PhotoPlaceholder(large: Boolean = false, retry: (() -> Unit)? = null) {
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier.fillMaxSize().background(if (large) Color.Black else colors.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        CompositionLocalProvider(
            LocalContentColor provides (if (large) Color.White else colors.onSurfaceVariant)
                .copy(alpha = if (retry == null) 0.42f else 0.9f)
        ) {
            if (retry == null) Glyph(R.drawable.ic_image, size = if (large) 50.dp else 23.dp)
            else Action(R.drawable.ic_refresh, "重试加载缩略图", click = retry)
        }
    }
}

@Composable
private fun Thumbnail(photo: Photo<*>, scale: ContentScale = ContentScale.Crop, done: () -> Unit = {}) {
    val large = scale == ContentScale.Fit
    if (photo.thumbnail == null) {
        PhotoPlaceholder(large)
        return
    }
    var retry by remember(photo.id, photo.thumbnail) { mutableIntStateOf(0) }
    var ready by remember(photo.id, photo.thumbnail, retry) { mutableStateOf(false) }
    var failed by remember(photo.id, photo.thumbnail, retry) { mutableStateOf(false) }
    val context = LocalContext.current
    val request =
        remember(photo.id, photo.thumbnail, retry) {
            ImageRequest.Builder(context)
                .data(photo.thumbnail)
                .size(256)
                .apply {
                    if (photo.capturedAt == null) setParameter("missingCaptureDate", photo.id, null)
                }
                .build()
        }
    Box(Modifier.fillMaxSize()) {
        if (!ready) PhotoPlaceholder(large)
        key(retry) {
            AsyncImage(request, photo.title, Modifier.fillMaxSize(), contentScale = scale,
                onSuccess = { ready = true; done() },
                onError = { failed = true; done() })
        }
        if (failed && !large) PhotoPlaceholder(retry = { retry++ })
    }
}

/** Gate remote requests by the actual grid layout, including section headers and filters. */
class ThumbnailOrder(private val visibleKeys: () -> List<String>) {
    constructor(state: LazyGridState) : this({
        state.layoutInfo.visibleItemsInfo.sortedBy { it.index }.mapNotNull { it.key as? String }
    })

    private val finished = mutableStateMapOf<String, Boolean>()
    var paused by mutableStateOf(false)
    private val next by derivedStateOf {
        if (paused) null else visibleKeys()
            .firstOrNull { it !in finished && !it.startsWith("load-more-") }
    }

    @Composable
    fun render(photo: Photo<*>) {
        val id = photo.id
        DisposableEffect(id) { onDispose { finished.remove(id) } }
        // A cache hit needs no camera I/O, even while original files are downloading.
        val cache = LocalContext.current.imageLoader.memoryCache
        val cached = remember(photo.thumbnail, cache) {
            val preview = photo.thumbnail as? SessionPreview
            preview != null && cache?.get(MemoryCache.Key(preview.memoryKey)) != null
        }
        if (cached || photo.thumbnail == null || photo.thumbnail is android.net.Uri && photo.thumbnail.authority == "media") {
            LaunchedEffect(id) { finished[id] = true }
            Thumbnail(photo)
        } else if (finished[id] == true || id == next) {
            Thumbnail(photo) { finished[id] = true }
        } else PhotoPlaceholder()
    }
}

@Composable
private fun BadgeText(label: String, modifier: Modifier) {
    Text(
        label,
        modifier
            .padding(5.dp)
            .background(Color(0xe812201b), RoundedCornerShape(4.dp))
            .padding(horizontal = 5.dp, vertical = 2.dp),
        color = Color.White,
        style = MaterialTheme.typography.labelSmall,
    )
}

@OptIn(ExperimentalFoundationApi::class)
fun <T> LazyGridScope.photos(
    library: PhotoLibrary<T>,
    grid: Boolean,
    selected: Set<String> = emptySet(),
    selecting: Boolean = false,
    toggle: ((String) -> Unit)? = null,
    thumbnailOrder: ThumbnailOrder? = null,
    open: (Photo<T>) -> Unit,
) {
    library.sections.forEach { (day, entries) ->
        item(span = { GridItemSpan(maxLineSpan) }) { Section("$day  ·  ${entries.size} 张") }
        items(entries, key = { it.id }) { photo ->
            val checked = photo.id in selected
            val selectable = photo.formats.isNotEmpty() && toggle != null
            Row(
                Modifier.fillMaxWidth()
                    .clip(RoundedCornerShape(7.dp))
                    .semantics {
                        contentDescription =
                            photo.title +
                                " · " +
                                photo.label +
                                if (photo.saveLabel.isNotEmpty()) " · ${photo.saveLabel}" else ""
                        if (selecting && selectable) this.selected = checked
                    }
                    .combinedClickable(
                        enabled = !selecting || selectable,
                        onClick = { if (selecting) toggle?.invoke(photo.id) else open(photo) },
                        onLongClick =
                            if (selectable) {
                                { toggle(photo.id) }
                            } else null,
                    ),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    (if (grid) Modifier.fillMaxWidth().aspectRatio(1.13f) else Modifier.size(78.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    if (thumbnailOrder != null) thumbnailOrder.render(photo) else Thumbnail(photo)
                    if (checked)
                        Box(
                            Modifier.matchParentSize()
                                .border(3.dp, MaterialTheme.colorScheme.secondaryContainer)
                        )
                    if (grid) BadgeText(photo.label, Modifier.align(Alignment.BottomStart))
                    if (photo.saveLabel.isNotEmpty())
                        BadgeText(
                            photo.saveLabel,
                            Modifier.align(Alignment.TopStart),
                        )
                    if (selecting && selectable)
                        Checkbox(
                            checked,
                            null,
                            Modifier.align(Alignment.TopEnd).padding(4.dp),
                            colors = CheckboxDefaults.colors(uncheckedColor = Color.White),
                        )
                }
                if (!grid)
                    Column(Modifier.padding(12.dp)) {
                        Text(photo.title, maxLines = 1)
                        Text(photo.label, style = MaterialTheme.typography.bodySmall)
                    }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun <T> PhotoViewer(
    photos: List<Photo<T>>,
    initial: Int,
    close: () -> Unit,
    selected: Set<String>? = null,
    allowPrefetch: Boolean = false,
    preloadLocalPages: Boolean = false,
    more: (() -> Unit)? = null,
    preview: (Photo<T>) -> Any? = { it.preview },
    information: (@Composable (Photo<T>) -> Unit)? = null,
    actions: @Composable FlowRowScope.(Photo<T>) -> Unit,
) {
    if (photos.isEmpty()) return
    val pager =
        rememberPagerState(initialPage = initial.coerceIn(0, photos.lastIndex)) { photos.size }
    var requestedAfter by remember { mutableStateOf<Int?>(null) }
    LaunchedEffect(photos.size) {
        requestedAfter?.let {
            if (photos.size > it) {
                pager.scrollToPage(it)
                requestedAfter = null
            }
        }
    }
    val index = pager.currentPage
    val photo = photos[index]
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    var activeZoom by remember { mutableStateOf<ZoomState?>(null) }
    var viewportCenter by remember { mutableStateOf(Offset.Zero) }
    val zoomed = (activeZoom?.scale ?: 1f) > 1.01f
    fun zoom() {
        val state = activeZoom ?: return
        scope.launch { state.changeScale(if (zoomed) 1f else 2.5f, viewportCenter) }
    }
    fun jump(i: Int) {
        scope.launch { pager.scrollToPage(i) }
    }
    Dialog(
        close,
        properties =
            DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
    ) {
        val view = androidx.compose.ui.platform.LocalView.current
        val light = MaterialTheme.colorScheme.surface.luminance() > 0.5f
        LaunchedEffect(view, light) {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@LaunchedEffect
            androidx.core.view.WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = light
                isAppearanceLightNavigationBars = light
            }
        }
        Surface(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().windowInsetsPadding(controlInsets())) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Action(R.drawable.ic_back, "关闭照片预览", click = close)
                    Column(Modifier.weight(1f)) {
                        Text(
                            photo.title,
                            maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleMedium,
                        )
                        Text(
                            if (selected == null) "手机相册" else "相机相册",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    information?.invoke(photo)
                    Action(
                        if (zoomed) R.drawable.ic_zoom_out else R.drawable.ic_zoom,
                        if (zoomed) "还原照片" else "放大照片",
                        enabled = preview(photo) != null || photo.thumbnail != null,
                        click = ::zoom,
                    )
                }
                HorizontalPager(
                    pager,
                    Modifier.weight(1f).fillMaxWidth().clipToBounds().background(Color.Black),
                    beyondViewportPageCount = if (preloadLocalPages) 1 else 0,
                    key = { photos[it].id },
                ) { page ->
                    val current = photos[page]
                    val active = page == index
                    val data = if (active || preloadLocalPages) preview(current) else null
                    var retry by remember(data) { mutableIntStateOf(0) }
                    var failed by remember(data, retry) { mutableStateOf(false) }
                    var loaded by remember(data, retry) { mutableStateOf(false) }
                    val zoomState = key(current.id, data) { rememberZoomState(maxScale = 6f) }
                    DisposableEffect(active, zoomState) {
                        if (active) activeZoom = zoomState
                        onDispose { if (activeZoom === zoomState) activeZoom = null }
                    }
                    Box(Modifier.fillMaxSize().clipToBounds()) {
                        Box(
                            Modifier.fillMaxSize()
                                .onSizeChanged {
                                    viewportCenter = Offset(it.width / 2f, it.height / 2f)
                                }
                                .zoomable(
                                    zoomState,
                                    zoomEnabled =
                                        active && (data != null || current.thumbnail != null),
                                )
                        ) {
                            if (!loaded) {
                                if (!preloadLocalPages && (!active || current.thumbnail == data)) PhotoPlaceholder(large = true)
                                else Thumbnail(current, ContentScale.Fit)
                            }
                            if (data != null && (preloadLocalPages || loaded || !pager.isScrollInProgress))
                                key(retry) {
                                    val request =
                                        remember(data) {
                                            ImageRequest.Builder(context)
                                                .data(data)
                                                .apply {
                                                    if (data is com.kitsch.gx85sync.platform.SessionPreview) {
                                                        size(if (Runtime.getRuntime().maxMemory() >= 256L shl 20) 2560 else 1600)
                                                    }
                                                    if (current.capturedAt == null)
                                                        setParameter(
                                                            "missingCaptureDate",
                                                            current.id,
                                                            null,
                                                        )
                                                }
                                                .build()
                                        }
                                    AsyncImage(
                                        request,
                                        current.title,
                                        Modifier.fillMaxSize(),
                                        contentScale = ContentScale.Fit,
                                        onSuccess = {
                                            val drawable = it.result.drawable
                                            if (
                                                drawable.intrinsicWidth > 0 &&
                                                    drawable.intrinsicHeight > 0
                                            ) {
                                                zoomState.setContentSize(
                                                    Size(
                                                        drawable.intrinsicWidth.toFloat(),
                                                        drawable.intrinsicHeight.toFloat(),
                                                    )
                                                )
                                            }
                                            loaded = true
                                        },
                                        onError = { failed = true },
                                    )
                                }
                        }
                        if (active && loaded && allowPrefetch && !pager.isScrollInProgress) {
                            LaunchedEffect(index) {
                                val adjacent = photos.getOrNull(index + 1) ?: return@LaunchedEffect
                                val next = adjacent.preview ?: return@LaunchedEffect
                                if (next is com.kitsch.gx85sync.platform.SessionPreview) return@LaunchedEffect
                                kotlinx.coroutines.delay(300)
                                val request =
                                    ImageRequest.Builder(context)
                                        .data(next)
                                        .apply {
                                            if (adjacent.capturedAt == null)
                                                setParameter(
                                                    "missingCaptureDate",
                                                    adjacent.id,
                                                    null,
                                                )
                                        }
                                        .build()
                                context.imageLoader.execute(request)
                            }
                        }
                        if (active && !loaded)
                            Box(Modifier.align(Alignment.BottomCenter).padding(10.dp)) {
                                when {
                                    failed ->
                                        TonalButton(onClick = { retry++ }) { Text("清晰图加载失败 · 重试") }
                                    data == null ->
                                        Text(
                                            if (current.thumbnail == null) "暂无预览" else "仅提供缩略图",
                                            color = Color.White,
                                        )
                                    else -> {
                                        var showProgress by remember(data) { mutableStateOf(!preloadLocalPages) }
                                        if (!showProgress) LaunchedEffect(data) {
                                            kotlinx.coroutines.delay(200)
                                            showProgress = true
                                        }
                                        if (showProgress) CircularProgressIndicator(Modifier.size(22.dp))
                                    }
                                }
                            }
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Action(R.drawable.ic_previous, "上一张", index > 0) { jump(index - 1) }
                    Column(
                        Modifier.weight(1f),
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Text(
                            "${index+1} / ${photos.size} · ${photo.day.replace(" ", "")}",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(
                            photo.label + if (photo.saveLabel.isNotEmpty()) " · ${photo.saveLabel}" else "",
                            style = MaterialTheme.typography.bodySmall,
                        )
                    }
                    Action(R.drawable.ic_chevron, "下一张", index < photos.lastIndex || more != null) {
                        if (index < photos.lastIndex) jump(index + 1)
                        else {
                            requestedAfter = photos.size
                            more?.invoke()
                        }
                    }
                }
                if (selected != null) {
                    val strip = rememberLazyListState(initialFirstVisibleItemIndex = index)
                    val order = remember(strip) {
                        ThumbnailOrder {
                            strip.layoutInfo.visibleItemsInfo.mapNotNull { it.key as? String }
                        }
                    }
                    val width = strip.layoutInfo.viewportSize.width
                    val itemWidth = with(LocalDensity.current) { 50.dp.roundToPx() }
                    LaunchedEffect(pager.settledPage, width) {
                        if (width > 0) {
                            val offset = -((width - itemWidth) / 2 - strip.layoutInfo.beforeContentPadding).coerceAtLeast(0)
                            strip.animateScrollToItem(pager.settledPage, offset)
                        }
                    }
                    LazyRow(
                        state = strip,
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(5.dp, Alignment.CenterHorizontally),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 3.dp),
                    ) {
                        items(count = photos.size, key = { photos[it].id }) { i ->
                            val frame = photos[i]
                            val current = index == i
                            Box(
                                Modifier.size(50.dp)
                                    .clip(RoundedCornerShape(7.dp))
                                    .semantics { this.selected = current }
                                    .clickable { jump(i) }
                            ) {
                                order.render(frame)
                                if (frame.id in selected) BadgeText("✓", Modifier)
                                if (current)
                                    Box(
                                        Modifier.matchParentSize()
                                            .border(
                                                3.dp,
                                                MaterialTheme.colorScheme.primary,
                                                RoundedCornerShape(7.dp),
                                            )
                                    )
                            }
                        }
                    }
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)) {
                    ActionGroup { actions(photo) }
                }
            }
        }
    }
}
