package com.kitsch.gx85sync.core

import android.content.Context
import camferry.Session
import com.kitsch.gx85sync.data.DownloadRepository
import com.kitsch.gx85sync.data.LocalGalleryRepository
import com.kitsch.gx85sync.data.MediaStoreWriter
import com.kitsch.gx85sync.data.SettingsStore
import com.kitsch.gx85sync.net.CameraNetworkMonitor
import com.kitsch.gx85sync.platform.ComponentManager
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import com.kitsch.gx85sync.platform.ProviderAdapter

class AppContainer(context: Context) {
    @Volatile var visible = false
    val appContext: Context = context.applicationContext
    val metadata = com.kitsch.gx85sync.data.PhotoMetadata()
    val components = ComponentManager(appContext)
    val packageDownload = com.kitsch.gx85sync.platform.PackageDownload(appContext, components)
    val settingsStore = SettingsStore(appContext) {
        val inventory = components.inventory()
        inventory.installed.keys.filter(inventory::enabled)
            .mapNotNull { runCatching { components.profile(it) }.getOrNull() }
            .sortedWith(compareByDescending<camferry.ConnectionProfile> { it.autoConnect }.thenBy { it.label })
            .firstOrNull()?.plugin.orEmpty()
    }
    val networkMonitor = CameraNetworkMonitor(appContext)
    val photoCache = com.kitsch.gx85sync.platform.PhotoDiskCache(appContext.cacheDir.resolve("photo-cache"))
    val mediaStore = MediaStoreWriter(appContext)
    val localGalleryRepository = LocalGalleryRepository(appContext)
    val sessions: SessionManager = SessionManager { downloadRepository.busy }
    val sessionNetwork get() = sessions.network

    suspend fun connect(id: String): Session = connect(id, null)

    suspend fun reconnect(session: Session) = connect(session.source.adapter, session)

    private suspend fun connect(id: String, expected: Session?): Session = withContext(Dispatchers.IO) {
        if (expected != null) check(sessions.active.value === expected && !downloadRepository.busy)
        val profile = components.profile(id)
        val address = settingsStore.address(profile).first()
        val host = profile.networkHost(address)
        if (host != null && (!networkMonitor.monitoring || networkMonitor.state.value.cameraIp != host))
            networkMonitor.startMonitoring(host)
        val network = host?.let { target ->
            networkMonitor.refresh(target).network ?: withTimeoutOrNull(3000) {
                networkMonitor.state.first { it.cameraIp == target && it.connected }.network
            } ?: error("请连接设备 Wi-Fi")
        }
        sessions.connect(
            open = {
                ProviderAdapter(id, appContext.contentResolver, components, appContext, photoCache,
                    network, settingsStore).connect(address)
            },
            validate = {
                check(settingsStore.selectedPlugin.first() == id &&
                    settingsStore.address(profile).first() == address &&
                    (network == null || networkMonitor.refresh().network == network)) {
                    "网络或插件已切换，请重新连接"
                }
            },
            recover = downloadRepository::recover,
            connectedNetwork = network,
            expected = expected,
        )
    }

    fun disconnect(expected: Session? = sessions.active.value) {
        cleanupScope.launch {
            runCatching { sessions.disconnect(expected) }
                .onFailure { AppLog.w("Session", "传输期间无法断开连接") }
        }
    }

    val downloadRepository: DownloadRepository =
        DownloadRepository(
            context = appContext,
            settingsStore = settingsStore,
            mediaStore = mediaStore,
            currentSession = { sessions.active.value },
        )

    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        cleanupScope.launch {
            photoCache.purgePreviousRuns()
            appContext.cacheDir.resolve("thumb_cache").deleteRecursively()
        }
    }
}
