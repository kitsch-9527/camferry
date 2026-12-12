package com.kitsch.gx85sync.core

import android.content.Context
import camferry.Session
import kotlinx.coroutines.*
import com.kitsch.gx85sync.platform.ComponentManager
import com.kitsch.gx85sync.protocol.openLumixOriginal
import com.kitsch.gx85sync.data.CameraRepository
import com.kitsch.gx85sync.data.DownloadRepository
import com.kitsch.gx85sync.data.LocalGalleryRepository
import com.kitsch.gx85sync.data.MediaStoreWriter
import com.kitsch.gx85sync.data.SettingsStore
import com.kitsch.gx85sync.net.CameraNetworkMonitor
import com.kitsch.gx85sync.net.Http
import com.kitsch.gx85sync.net.SsdpClient
import com.kitsch.gx85sync.protocol.DescriptionParser
import com.kitsch.gx85sync.protocol.DidlParser
import com.kitsch.gx85sync.protocol.DlnaClient
import com.kitsch.gx85sync.protocol.Gx85Defaults

class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val components = ComponentManager(appContext)
    val settingsStore = SettingsStore(appContext)
    val networkMonitor = CameraNetworkMonitor(appContext)
    val mediaStore = MediaStoreWriter(appContext)
    val localGalleryRepository = LocalGalleryRepository(appContext)
    val ssdpClient = SsdpClient()
    val descriptionParser = DescriptionParser()
    val didlParser = DidlParser()
    val dlnaClient = DlnaClient(Http.client, didlParser)
    val cameraRepository = CameraRepository(
        network = { address ->
            val link = networkMonitor.refresh(address)
            com.kitsch.gx85sync.data.CameraLink(link.connected, link.bssid)
        },
        ssdpClient = ssdpClient,
        descriptionParser = descriptionParser,
        dlnaClient = dlnaClient,
        http = Http.client,
    )
    fun source() = cameraRepository.camera.value?.let {
        camferry.Source("dev.camferry.plugin.gx85", requireNotNull(it.udn ?: it.friendlyName), "card")
    }

    val downloadRepository = DownloadRepository(
        context = appContext,
        settingsStore = settingsStore,
        mediaStore = mediaStore,
        cameraSource = ::source,
        openOriginal = { key ->
            val item = cameraRepository.browseAll().items.single { it.id == key.objectId && it.generation == key.generation }
            openLumixOriginal(requireNotNull(item.urlFor(com.kitsch.gx85sync.protocol.DownloadFileType.valueOf(key.variant))))
        },
        ensureNetwork = {
            val cameraIp = cameraRepository.camera.value?.host ?: Gx85Defaults.CAMERA_IP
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
