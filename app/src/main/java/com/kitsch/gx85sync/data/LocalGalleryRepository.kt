package com.kitsch.gx85sync.data

import androidx.core.net.toUri
import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.core.HostDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale

enum class GalleryFilter(val label: String) {
    ALL("全部"),
    JPG_ONLY("JPG"),
    RAW_ONLY("RAW"),
    PAIRED("JPG+RAW"),
}

data class LocalMediaFile(
    val uri: Uri,
    val displayName: String,
    val type: DownloadFileType,
    val sizeBytes: Long,
    val dateTakenMillis: Long?,
    val dateModifiedMillis: Long,
    val sourceLabel: String,
    val isDocumentTree: Boolean,
)

data class LocalPhotoGroup(
    val key: String,
    val jpg: LocalMediaFile?,
    val raw: LocalMediaFile?,
    val primaryDateMillis: Long,
) {
    val origin get() = camferry.PhotoOrigin.parse(thumbnailFile?.displayName.orEmpty())
    val hasJpg: Boolean get() = jpg != null
    val hasRaw: Boolean get() = raw != null
    val formatBadge: String
        get() = when {
            hasJpg && hasRaw -> "JPG+RAW"
            hasJpg -> "JPG"
            else -> "RAW"
        }
    val thumbnailFile: LocalMediaFile? get() = jpg ?: raw
}

class LocalGalleryRepository(
    context: Context,
) {
    private val legacy by lazy { LegacyPictures(context) }
    private val resolver = context.contentResolver
    private val metadata = MediaStoreWriter(context)
    private val dates = android.util.LruCache<String, Long>(2048)
    private val picturesPath = "${Environment.DIRECTORY_PICTURES}/${HostDefaults.GALLERY_ALBUM}"
    private val downloadsPath = "${Environment.DIRECTORY_DOWNLOADS}/${HostDefaults.GALLERY_ALBUM}"

    suspend fun localFiles(rawTreeUri: String?): List<LocalMediaFile> = withContext(Dispatchers.IO) {
        val files = ArrayList<LocalMediaFile>()
        if (Build.VERSION.SDK_INT >= 29) {
            files += scanMediaStoreImages()
            files += scanMediaStoreDownloads()
        } else {
            for (file in legacy.files()) {
                val type = detectType(file.name) ?: continue
                files += LocalMediaFile(
                    uri = legacy.uri(file),
                    displayName = file.name,
                    type = type,
                    sizeBytes = file.length(),
                    dateTakenMillis = null,
                    dateModifiedMillis = file.lastModified(),
                    sourceLabel = picturesPath,
                    isDocumentTree = false,
                )
            }
        }
        if (!rawTreeUri.isNullOrBlank()) {
            files += scanDocumentTree(rawTreeUri)
        }
        files
    }

    suspend fun scanAllGroups(rawTreeUri: String?): List<LocalPhotoGroup> = withContext(Dispatchers.IO) {
        groupFiles(localFiles(rawTreeUri).map { file ->
            if (file.dateTakenMillis != null || file.type != DownloadFileType.JPG) file
            else {
                val key = "${file.uri}:${file.dateModifiedMillis}:${file.sizeBytes}"
                val date = dates.get(key) ?: (metadata.readExifDateTaken(file.uri) ?: 0L).also { dates.put(key, it) }
                file.copy(dateTakenMillis = date.takeIf { it > 0L })
            }
        })
    }

    @androidx.annotation.RequiresApi(29)
    private fun scanMediaStoreImages(): List<LocalMediaFile> {
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.Images.Media.DATE_TAKEN,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING}=0"
        val args = arrayOf("$picturesPath%")
        val out = ArrayList<LocalMediaFile>()
        runCatching {
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val takenCol = cursor.getColumnIndex(MediaStore.Images.Media.DATE_TAKEN)
                val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                if (idCol < 0 || nameCol < 0) return@use
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol) ?: continue
                    val type = detectType(name) ?: continue
                    val id = cursor.getLong(idCol)
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 0L) continue
                    val taken = if (takenCol >= 0 && !cursor.isNull(takenCol)) cursor.getLong(takenCol) else null
                    val mod = if (modCol >= 0) cursor.getLong(modCol) * 1000L else 0L
                    out += LocalMediaFile(
                        uri = ContentUris.withAppendedId(collection, id),
                        displayName = name,
                        type = type,
                        sizeBytes = size,
                        dateTakenMillis = taken?.takeIf { it > 0L },
                        dateModifiedMillis = mod,
                        sourceLabel = "Pictures/GX85Sync",
                        isDocumentTree = false,
                    )
                }
            }
        }
        return out
    }

    @androidx.annotation.RequiresApi(29)
    private fun scanMediaStoreDownloads(): List<LocalMediaFile> {
        val collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
            MediaStore.MediaColumns.SIZE,
            MediaStore.MediaColumns.DATE_MODIFIED,
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND ${MediaStore.MediaColumns.IS_PENDING}=0"
        val args = arrayOf("$downloadsPath%")
        val out = ArrayList<LocalMediaFile>()
        runCatching {
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(MediaStore.MediaColumns.SIZE)
                val modCol = cursor.getColumnIndex(MediaStore.MediaColumns.DATE_MODIFIED)
                if (idCol < 0 || nameCol < 0) return@use
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol) ?: continue
                    val rawType = detectType(name)?.takeIf { it.isRaw } ?: continue
                    val id = cursor.getLong(idCol)
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 0L) continue
                    val mod = if (modCol >= 0) cursor.getLong(modCol) * 1000L else 0L
                    out += LocalMediaFile(
                        uri = ContentUris.withAppendedId(collection, id),
                        displayName = name,
                        type = rawType,
                        sizeBytes = size,
                        dateTakenMillis = null,
                        dateModifiedMillis = mod,
                        sourceLabel = "Download/GX85Sync",
                        isDocumentTree = false,
                    )
                }
            }
        }
        return out
    }

    private fun scanDocumentTree(treeUriString: String): List<LocalMediaFile> {
        val treeUri = treeUriString.toUri()
        val hasPerm = resolver.persistedUriPermissions.any { it.uri == treeUri && it.isReadPermission }
        if (!hasPerm) return emptyList()
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return emptyList()
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
            DocumentsContract.Document.COLUMN_LAST_MODIFIED,
        )
        val out = ArrayList<LocalMediaFile>()
        runCatching {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                val modCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_LAST_MODIFIED)
                if (idCol < 0 || nameCol < 0) return@use
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol) ?: continue
                    val type = detectType(name) ?: continue
                    val docId = cursor.getString(idCol) ?: continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 0L
                    if (size <= 0L) continue
                    val mod = if (modCol >= 0) cursor.getLong(modCol) else 0L
                    out += LocalMediaFile(
                        uri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId),
                        displayName = name,
                        type = type,
                        sizeBytes = size,
                        dateTakenMillis = null,
                        dateModifiedMillis = mod,
                        sourceLabel = "自定义 RAW 目录",
                        isDocumentTree = true,
                    )
                }
            }
        }
        return out
    }

    companion object {
        fun detectType(displayName: String) = DownloadFileType.fromName(displayName)

        fun baseKey(displayName: String): String {
            val dot = displayName.lastIndexOf('.')
            val base = if (dot > 0) displayName.substring(0, dot) else displayName
            return base.uppercase(Locale.US)
        }

        fun groupFiles(files: List<LocalMediaFile>): List<LocalPhotoGroup> {
            val byKey = LinkedHashMap<String, Pair<LocalMediaFile?, LocalMediaFile?>>()
            for (file in files) {
                val key = if (camferry.PhotoOrigin.parse(file.displayName) == camferry.PhotoOrigin.unknown)
                    baseKey(file.displayName) else file.displayName.substringBeforeLast('.')
                val existing = byKey[key]
                byKey[key] = when (file.type) {
                    DownloadFileType.JPG -> (existing?.first ?: file) to existing?.second
                    else -> existing?.first to (existing?.second ?: file)
                }
            }
            return byKey.entries.map { (key, pair) ->
                val (jpg, raw) = pair
                val date = jpg?.dateTakenMillis
                    ?: raw?.dateTakenMillis
                    ?: maxOf(jpg?.dateModifiedMillis ?: 0L, raw?.dateModifiedMillis ?: 0L)
                LocalPhotoGroup(
                    key = key,
                    jpg = jpg,
                    raw = raw,
                    primaryDateMillis = date,
                )
            }.sortedWith(
                compareByDescending<LocalPhotoGroup> { it.primaryDateMillis }
                    .thenByDescending { it.key }
            )
        }
    }
}
