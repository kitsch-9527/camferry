package com.kitsch.gx85sync.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.protocol.Gx85Defaults
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.net.URLDecoder
import java.nio.charset.StandardCharsets
import java.security.SecureRandom

private val Context.gx85DataStore by preferencesDataStore(name = "gx85_settings")

class SettingsStore(context: Context) {
    private val appContext = context.applicationContext

    private object Keys {
        val CAMERA_IP = stringPreferencesKey("camera_ip")
        val DOWNLOADED_IDS = stringSetPreferencesKey("downloaded_ids")
        val DOWNLOADED_RAW_IDS = stringSetPreferencesKey("downloaded_raw_ids")
        val DOWNLOAD_FORMAT = stringPreferencesKey("download_format")
        val RAW_TREE_URI = stringPreferencesKey("raw_tree_uri")
        val ACC_CTRL_UUID = stringPreferencesKey("acc_ctrl_uuid")
        val USE_ACC_CTRL = booleanPreferencesKey("use_acc_ctrl")
        val ALBUM_GRID_MODE = booleanPreferencesKey("album_grid_mode")
    }

    val cameraIp: Flow<String> = appContext.gx85DataStore.data.map { prefs ->
        prefs[Keys.CAMERA_IP]?.takeIf { it.isNotBlank() } ?: Gx85Defaults.CAMERA_IP
    }

    val downloadedIds: Flow<Set<String>> = appContext.gx85DataStore.data.map { prefs ->
        prefs[Keys.DOWNLOADED_IDS] ?: emptySet()
    }

    val downloadedRawIds: Flow<Set<String>> = appContext.gx85DataStore.data.map { prefs ->
        prefs[Keys.DOWNLOADED_RAW_IDS] ?: emptySet()
    }

    val downloadFormat: Flow<DownloadFormat> = appContext.gx85DataStore.data.map { prefs ->
        DownloadFormat.fromStored(prefs[Keys.DOWNLOAD_FORMAT])
    }

    val rawTreeUri: Flow<String?> = appContext.gx85DataStore.data.map { prefs ->
        prefs[Keys.RAW_TREE_URI]?.takeIf { it.isNotBlank() }
    }

    val useAccCtrl: Flow<Boolean> = appContext.gx85DataStore.data.map { prefs ->
        prefs[Keys.USE_ACC_CTRL] ?: true
    }

    val albumGridMode: Flow<Boolean> = appContext.gx85DataStore.data.map { prefs ->
        prefs[Keys.ALBUM_GRID_MODE] ?: true
    }

    suspend fun setAlbumGridMode(isGrid: Boolean) {
        appContext.gx85DataStore.edit { it[Keys.ALBUM_GRID_MODE] = isGrid }
    }

    suspend fun setUseAccCtrl(enabled: Boolean) {
        appContext.gx85DataStore.edit { it[Keys.USE_ACC_CTRL] = enabled }
    }

    suspend fun setDownloadFormat(format: DownloadFormat) {
        appContext.gx85DataStore.edit { it[Keys.DOWNLOAD_FORMAT] = format.name }
    }

    suspend fun setRawTreeUri(uri: String?) {
        val normalized = uri?.trim()?.takeIf { it.isNotEmpty() }
        appContext.gx85DataStore.edit { prefs ->
            val previous = prefs[Keys.RAW_TREE_URI]?.takeIf { it.isNotBlank() }
            if (normalized == null) {
                prefs.remove(Keys.RAW_TREE_URI)
            } else {
                prefs[Keys.RAW_TREE_URI] = normalized
            }
            if (previous != normalized) {
                prefs.remove(Keys.DOWNLOADED_RAW_IDS)
            }
        }
    }

    suspend fun getOrCreateAccCtrlUuid(): String {
        val prefs = appContext.gx85DataStore.data.first()
        val existing = prefs[Keys.ACC_CTRL_UUID]
        if (!existing.isNullOrBlank()) return existing
        val bytes = ByteArray(6).also { SecureRandom().nextBytes(it) }
        val seed = bytes.joinToString("") { byte ->
            (byte.toInt() and 0xFF).toString(16).padStart(2, '0').uppercase()
        }
        val uuid = "4D454930-0100-1000-8001-$seed"
        appContext.gx85DataStore.edit { it[Keys.ACC_CTRL_UUID] = uuid }
        return uuid
    }

    suspend fun setCameraIp(ip: String) {
        val cleaned = ip.trim().ifBlank { Gx85Defaults.CAMERA_IP }
        appContext.gx85DataStore.edit { it[Keys.CAMERA_IP] = cleaned }
    }

    suspend fun markDownloaded(id: String, type: DownloadFileType = DownloadFileType.JPG) {
        val key = when (type) {
            DownloadFileType.JPG -> Keys.DOWNLOADED_IDS
            DownloadFileType.RW2 -> Keys.DOWNLOADED_RAW_IDS
        }
        appContext.gx85DataStore.edit { prefs ->
            prefs[key] = (prefs[key] ?: emptySet()) + id
        }
    }

    suspend fun clearDownloadedIds() {
        appContext.gx85DataStore.edit { prefs ->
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
