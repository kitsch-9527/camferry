package com.kitsch.gx85sync.core

import android.content.Context
import camferry.Session
import kotlinx.coroutines.*
import com.kitsch.gx85sync.platform.ComponentManager
import com.kitsch.gx85sync.data.DownloadRepository
import com.kitsch.gx85sync.data.LocalGalleryRepository
import com.kitsch.gx85sync.data.MediaStoreWriter
import com.kitsch.gx85sync.data.SettingsStore
import com.kitsch.gx85sync.net.CameraNetworkMonitor

class AppContainer(context: Context) {
    @Volatile var visible = false
    val appContext: Context = context.applicationContext
    val components = ComponentManager(appContext)
    val settingsStore = SettingsStore(appContext)
    val networkMonitor = CameraNetworkMonitor(appContext)
    val mediaStore = MediaStoreWriter(appContext)
    val localGalleryRepository = LocalGalleryRepository(appContext)
    val cameraRepository = com.kitsch.gx85sync.platform.CameraBridge(appContext, components, settingsStore, networkMonitor)
    fun source() = cameraRepository.source

    val downloadRepository = DownloadRepository(
        context = appContext,
        settingsStore = settingsStore,
        mediaStore = mediaStore,
        cameraSource = ::source,
        prepareOriginals = cameraRepository::prepare,
        openOriginal = cameraRepository::open,
        ensureNetwork = {
            val cameraIp = cameraRepository.camera.value?.host ?: HostDefaults.CAMERA_IP
            networkMonitor.refresh(cameraIp).connected
        },
    )

    private val cleanupScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    fun releaseAfterTransfers(session: Session) {
        cleanupScope.launch {
            while (downloadRepository.busy) delay(200)
            runCatching { session.close() }.onFailure { AppLog.w("协议", "释放连接失败") }
        }
    }
}
