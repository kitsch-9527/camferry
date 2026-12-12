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
import kotlinx.coroutines.flow.map
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

private val Context.cameraDataStore by preferencesDataStore(name = "camferry_v1")

class SettingsStore(context: Context, private val defaultPlugin: () -> String = { "" }) {
    private val appContext = context.applicationContext

    private object Keys {
        val DOWNLOADED_IDS = stringSetPreferencesKey("downloaded_ids")
        val DOWNLOADED_RAW_IDS = stringSetPreferencesKey("downloaded_raw_ids")
    }

    private fun addressKey(profile: ConnectionProfile) = stringPreferencesKey(profile.namespace + "address")
    private val formatKey = stringPreferencesKey("download_format")
    private val gridKey = booleanPreferencesKey("album_grid_mode")
    private val treeKey = stringPreferencesKey("raw_tree_uri")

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
    val selectedPlugin = appContext.cameraDataStore.data.map { it[selectedKey] ?: defaultPlugin() }.distinctUntilChanged()
    suspend fun selectPlugin(id: String) {
        appContext.cameraDataStore.edit { it[selectedKey] = id }
    }
    private val galleryGridKey = booleanPreferencesKey("gallery_grid")
    val galleryGridMode = appContext.cameraDataStore.data.map { it[galleryGridKey] ?: true }.distinctUntilChanged()
    suspend fun setGalleryGridMode(grid: Boolean) {
        appContext.cameraDataStore.edit { it[galleryGridKey] = grid }
    }

    private fun optionKey(profile: ConnectionProfile, key: String) =
        booleanPreferencesKey(profile.namespace + "switch/$key")

    fun option(profile: ConnectionProfile, key: String) = appContext.cameraDataStore.data.map {
        it[optionKey(profile, key)] ?: profile.switches.single { control -> control.key == key }.default
    }.distinctUntilChanged()

    suspend fun setOption(profile: ConnectionProfile, value: Boolean, key: String) {
        appContext.cameraDataStore.edit { it[optionKey(profile, key)] = value }
    }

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

    val albumGridMode: Flow<Boolean> = appContext.cameraDataStore.data.map { prefs ->
        prefs[gridKey] ?: true
    }

    suspend fun setAlbumGridMode(isGrid: Boolean) {
        appContext.cameraDataStore.edit { it[gridKey] = isGrid }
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

    suspend fun markDownloaded(id: String, type: DownloadFileType = DownloadFileType.JPG) {
        val key = when (type) {
            DownloadFileType.JPG -> Keys.DOWNLOADED_IDS
            else -> Keys.DOWNLOADED_RAW_IDS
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
