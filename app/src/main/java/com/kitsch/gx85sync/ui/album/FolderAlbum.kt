package com.kitsch.gx85sync.ui.album

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import camferry.*
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.platform.SessionPreview
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.ui.*
import com.kitsch.gx85sync.ui.components.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

private class FolderBrowser : ViewModel() {
    var path by mutableStateOf("")
    var page by mutableStateOf(Page(emptyList(), emptyList(), null))
    var loading by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
    private var loaded by mutableStateOf<Session?>(null)

    // Compose can render a replacement session before the attach effect runs.
    fun pageFor(session: Session): Page? = page.takeIf { loaded === session }

    private lateinit var repository: MediaRepository

    fun attach(session: Session) {
        if (loaded === session) return
        loaded = session
        repository = MediaRepository(session)
        page = Page(emptyList(), emptyList(), null)
        path = ""
        load()
    }

    fun load(folder: String = path, more: Boolean = false) {
        if (loading) return
        val session = loaded ?: return
        val browser = repository
        loading = true
        error = null
        viewModelScope.launch {
            try {
                val result = withContext(Dispatchers.IO) { browser.load(folder, more) }
                if (loaded !== session) return@launch
                path = folder
                page = result
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (loaded === session) error = e.message ?: "无法读取相册"
            } finally {
                loading = false
                if (loaded !== session) load()
            }
        }
    }
}

private fun Session.describe(
    media: Media,
    dates: Map<String, Long>,
    local: Map<String, com.kitsch.gx85sync.data.LocalMediaFile>,
): Photo<Map<DownloadFileType, Asset>>? {
    val id = media.assets.firstOrNull()?.key?.mediaId() ?: return null
    val previews = media.previews()
    val originals =
        media
            .importable()
            .groupBy { requireNotNull(it.importType()) }
            .mapValues { (_, variants) ->
                variants.maxWith(
                    compareBy<Asset> { it.role == Role.ORIGINAL }.thenBy { it.size ?: 0L }
                )
            }
    val saved = originals.mapNotNull { (type, asset) ->
        val file = local[origin.fileName(asset.importId(), type.extension)] ?: return@mapNotNull null
        if (asset.size != null && file.sizeBytes != asset.size) return@mapNotNull null
        type to file.uri
    }.toMap()
    val localPreview = saved[DownloadFileType.JPG] ?: saved.values.firstOrNull()
    return Photo(
        originals,
        id,
        media.title,
        localPreview ?: previews.firstOrNull()?.let { SessionPreview(this, it) },
        localPreview ?: previews.lastOrNull()?.let { SessionPreview(this, it) },
        media.capturedAtMillis ?: dates[id],
        originals.keys,
        saved.keys,
        originals.mapNotNull { (type, asset) -> asset.size?.let { type to it } }.toMap(),
        originals.values.any { it.role != Role.ORIGINAL },
    )
}

@Composable
fun FolderAlbum(container: AppContainer, session: Session) {
    val model: FolderBrowser =
        viewModel(factory = viewModelFactory { initializer { FolderBrowser() } })
    val link by container.networkMonitor.state.collectAsState()
    val queue by container.downloadRepository.queue.collectAsState()
    val network = remember(session) { container.sessionNetwork }
    val matches = network == null || (link.connected && network == link.network)
    // Some devices miss onLost when returning from a transfer or the Wi-Fi settings.
    val lifecycle = androidx.lifecycle.compose.LocalLifecycleOwner.current.lifecycle
    LaunchedEffect(session, lifecycle) {
        if (network != null) lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            container.sessions.monitorNetwork(session, container.networkMonitor)
        }
    }
    var retry by remember(session) { mutableIntStateOf(0) }
    var reconnecting by remember(session) { mutableStateOf(false) }
    var connectionError by remember(session) { mutableStateOf<String?>(null) }
    val folder = model.path
    LaunchedEffect(session, lifecycle, matches, queue.running, retry, folder) {
        if (!matches || queue.running || retry > 0) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.RESUMED) {
            container.sessions.watchDirectory(session, folder, { model.page.total },
                { model.loading || model.path != folder }, { model.load() }, { retry++ })
        }
    }
    LaunchedEffect(session, link.network, queue.running, retry) {
        if (matches && retry == 0) {
            model.attach(session)
        } else if ((network == null || link.connected) && !queue.running) {
            reconnecting = true
            connectionError = null
            try {
                container.reconnect(session)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                connectionError = "无法恢复相机会话，请确认设备仍在共享照片。"
            } finally {
                reconnecting = false
            }
        }
    }
    val dates by container.metadata.capturedAt.collectAsState()
    val tree by container.settingsStore.rawTreeUri.collectAsState(null)
    val published by container.downloadRepository.published.collectAsState()
    val local by produceState(initialValue = emptyMap<String, com.kitsch.gx85sync.data.LocalMediaFile>(), session, tree, published) {
        value = container.localGalleryRepository.localFiles(tree).associateBy { it.displayName }
    }
    val locale = androidx.compose.ui.platform.LocalConfiguration.current.locales[0]
    val date = remember(locale) { java.text.SimpleDateFormat("yyyy-MM-dd HH:mm", locale) }
    val currentPage = model.pageFor(session)
    val page = currentPage ?: Page(emptyList(), emptyList(), null)
    val photos =
        remember(session, page, dates, local) {
            page.media.mapNotNull { session.describe(it, dates, local) }
        }
    key(session, model.path) {
        CameraPicker(
            container,
            photos,
            session.origin.display.takeIf { matches && connectionError == null && !reconnecting },
            page.total,
            currentPage == null || model.loading || reconnecting,
            when {
                reconnecting -> "正在重新连接相机…"
                !matches && !link.connected -> "相机 Wi-Fi 已断开，请重新连接。"
                else -> connectionError ?: model.error
            },
            if (session.identityScope != IdentityScope.STABLE && page.media.any { it.importable().any { asset -> asset.deviceFingerprint == null } }) "仅本次连接内去重" else null,
            { if (model.error != null) retry++ else model.load() },
            if (page.next != null) {
                { model.load(more = true) }
            } else null,
            { if (link.connected) retry++ else container.networkMonitor.openWifiSettings() },
            { container.disconnect(session) },
            pageKey = page.next,
            folderCount = page.folders.size,
            submit = { plan ->
                val assets = plan.pendingFiles.map { (photo, type) -> photo.source.getValue(type) }
                check(container.sessions.active.value === session) { "设备已切换，请重新选择" }
                container.downloadRepository.enqueueAssets(session, assets)
            },
        ) {
            if (currentPage != null && model.path.isNotEmpty()) QuietButton(onClick = { model.load("") }) { Text("返回根目录") }
            page.folders.forEach { folder ->
                val time = folder.modifiedAtMillis ?: folder.firstPhotoAtMillis
                val detail = if (time == null) "未提供修改时间" else {
                    val label = if (folder.modifiedAtMillis != null) "修改时间" else "首张照片"
                    "$label  ${date.format(java.util.Date(time))}"
                }
                Option(R.drawable.ic_folder, folder.title, detail) { model.load(folder.id) }
            }
        }
    }
}
