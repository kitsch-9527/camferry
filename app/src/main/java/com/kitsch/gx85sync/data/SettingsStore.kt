package com.kitsch.gx85sync.data

import android.content.Context
import camferry.ConnectionProfile
import kotlinx.coroutines.flow.distinctUntilChanged
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.DownloadFormat
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

private val Context.cameraDataStore by preferencesDataStore(name = "camferry_v1")

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext

    private val gx = ConnectionProfile.gx85
    private object Keys {
        val DOWNLOADED_IDS = stringSetPreferencesKey("downloaded_ids")
        val DOWNLOADED_RAW_IDS = stringSetPreferencesKey("downloaded_raw_ids")
    }

    private fun addressKey(profile: ConnectionProfile) = stringPreferencesKey(profile.namespace + "address")
    private val formatKey = stringPreferencesKey(gx.namespace + "download_format")
    private val uuidKey = stringPreferencesKey(gx.namespace + "acc_ctrl_uuid")
    private val officialKey = booleanPreferencesKey(gx.namespace + "use_acc_ctrl")
    private val gridKey = booleanPreferencesKey(gx.namespace + "album_grid_mode")
    private val treeKey = stringPreferencesKey(gx.namespace + "raw_tree_uri")

    fun address(profile: ConnectionProfile): Flow<String> = appContext.cameraDataStore.data.map { prefs ->
        val value = prefs[addressKey(profile)]
        value?.takeIf { it.isNotBlank() } ?: profile.defaultAddress
    }.distinctUntilChanged()

    suspend fun setAddress(profile: ConnectionProfile, input: String) {
        val value = profile.normalize(input)
        appContext.cameraDataStore.edit { prefs ->
            if (input.isBlank()) prefs.remove(addressKey(profile)) else prefs[addressKey(profile)] = value
        }
    }

    private val selectedKey = stringPreferencesKey("active_plugin")
    val selectedPlugin = appContext.cameraDataStore.data.map { it[selectedKey] ?: gx.plugin }.distinctUntilChanged()
    suspend fun selectPlugin(id: String) {
        appContext.cameraDataStore.edit { it[selectedKey] = id }
    }
    private val galleryGridKey = booleanPreferencesKey("gallery_grid")
    val galleryGridMode = appContext.cameraDataStore.data.map { it[galleryGridKey] ?: true }.distinctUntilChanged()
    suspend fun setGalleryGridMode(grid: Boolean) {
        appContext.cameraDataStore.edit { it[galleryGridKey] = grid }
    }

    val cameraIp = address(gx)

    val downloadedIds: Flow<Set<String>> = appContext.cameraDataStore.data.map { prefs ->
        prefs[Keys.DOWNLOADED_IDS] ?: emptySet()
    }

    val downloadedRawIds: Flow<Set<String>> = appContext.cameraDataStore.data.map { prefs ->
        prefs[Keys.DOWNLOADED_RAW_IDS] ?: emptySet()
    }

    val downloadFormat: Flow<DownloadFormat> = appContext.cameraDataStore.data.map { prefs ->
        DownloadFormat.fromStored(prefs[formatKey])
    }

    val rawTreeUri: Flow<String?> = appContext.cameraDataStore.data.map { prefs ->
        prefs[treeKey]?.takeIf { it.isNotBlank() }
    }

    val useAccCtrl: Flow<Boolean> = appContext.cameraDataStore.data.map { prefs ->
        prefs[officialKey] ?: true
    }

    val albumGridMode: Flow<Boolean> = appContext.cameraDataStore.data.map { prefs ->
        prefs[gridKey] ?: true
    }

    suspend fun setAlbumGridMode(isGrid: Boolean) {
        appContext.cameraDataStore.edit { it[gridKey] = isGrid }
    }

    suspend fun setUseAccCtrl(enabled: Boolean) {
        appContext.cameraDataStore.edit { it[officialKey] = enabled }
    }

    suspend fun setDownloadFormat(format: DownloadFormat) {
        appContext.cameraDataStore.edit { it[formatKey] = format.name }
    }

    suspend fun setRawTreeUri(uri: String?) {
        val normalized = uri?.trim()?.takeIf { it.isNotEmpty() }
        appContext.cameraDataStore.edit { prefs ->
            val previous = prefs[treeKey]?.takeIf { it.isNotBlank() }
            if (normalized == null) {
                prefs.remove(treeKey)
            } else {
                prefs[treeKey] = normalized
            }
            if (previous != normalized) {
                prefs.remove(Keys.DOWNLOADED_RAW_IDS)
            }
        }
    }

    suspend fun getOrCreateAccCtrlUuid(): String {
        val prefs = appContext.cameraDataStore.data.first()
        val existing = prefs[uuidKey]
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(6).also { SecureRandom().nextBytes(it) }
        val seed = bytes.joinToString("") { byte ->
            (byte.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase()
        }
        val uuid = "4D454930-0100-1000-8001-$seed"
        appContext.cameraDataStore.edit { it[uuidKey] = uuid }
        return uuid
    }

    suspend fun setCameraIp(ip: String) = setAddress(gx, ip)

    suspend fun markDownloaded(id: String, type: DownloadFileType = DownloadFileType.JPG) {
        val key = when (type) {
            DownloadFileType.JPG -> Keys.DOWNLOADED_IDS
            DownloadFileType.RW2 -> Keys.DOWNLOADED_RAW_IDS
        }
        appContext.cameraDataStore.edit { prefs ->
            prefs[key] = (prefs[key] ?: emptySet()) + id
        }
    }

    suspend fun clearDownloadedIds() {
        appContext.cameraDataStore.edit { prefs ->
            prefs.remove(Keys.DOWNLOADED_IDS)
            prefs.remove(Keys.DOWNLOADED_RAW_IDS)
        }
    }

    companion object {
        const val DEFAULT_RAW_PATH_LABEL = "默认（Pictures/GX85Sync）"

        fun formatTreeUriPath(uriString: String?): String {
            val raw = uriString?.trim()?.takeIf { it.isNotEmpty() } ?: return DEFAULT_RAW_PATH_LABEL
            val treePart = raw.substringAfter("/tree/", "")
                .substringBefore("/document/")
                .substringBefore('?')
                .takeIf { it.isNotEmpty() }
                ?: return raw
            val decoded = runCatching {
                URLDecoder.decode(treePart, StandardCharsets.UTF_8.name())
            }.getOrDefault(treePart)
            return when {
                decoded.startsWith("primary:", ignoreCase = true) -> {
                    val sub = decoded.substringAfter(':').trim('/')
                    if (sub.isEmpty()) "内部存储" else "内部存储/$sub"
                }
                decoded.contains(':') -> {
                    val volume = decoded.substringBefore(':')
                    val sub = decoded.substringAfter(':').trim('/')
                    if (sub.isEmpty()) volume else "$volume/$sub"
                }
                else -> decoded
            }
        }
    }
}
