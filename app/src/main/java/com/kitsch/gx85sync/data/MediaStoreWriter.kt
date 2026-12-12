package com.kitsch.gx85sync.data

import android.content.ContentUris
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import java.io.File
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.Gx85Defaults
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

data class PendingFile(
    val uri: Uri,
    val isDocumentTree: Boolean,
    val destination: File? = null,
)

class MediaStoreWriter(private val context: Context) {
    private val legacy by lazy { LegacyPictures(context) }
    private val resolver = context.contentResolver
    private val picturesRelativePath = "${Environment.DIRECTORY_PICTURES}/${Gx85Defaults.GALLERY_ALBUM}"
    private val downloadsRelativePath = "${Environment.DIRECTORY_DOWNLOADS}/${Gx85Defaults.GALLERY_ALBUM}"

    fun createPending(
        displayName: String,
        type: DownloadFileType = DownloadFileType.JPG,
        rawTreeUri: String? = null,
    ): PendingFile {
        if (type == DownloadFileType.RW2 && !rawTreeUri.isNullOrBlank()) {
            val uri = createInDocumentTree(rawTreeUri, displayName)
            return PendingFile(uri = uri, isDocumentTree = true)
        }

        if (Build.VERSION.SDK_INT < 29) return legacy.create(displayName)
        val nowSeconds = System.currentTimeMillis() / 1000
        if (type == DownloadFileType.JPG) {
            val uri = insertPending(
                collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                displayName = displayName,
                mimeType = type.mimeType,
                relativePath = picturesRelativePath,
                nowSeconds = nowSeconds,
            ) ?: error("MediaStore insert 失败")
            return PendingFile(uri = uri, isDocumentTree = false)
        }

        // Prefer Pictures/GX85Sync via MediaStore.Images so gallery & RAW editors index .RW2 directly.
        // Fall back to Downloads/GX85Sync if the ROM's MediaProvider rejects image/x-panasonic-rw2.
        val imageUri = runCatching {
            insertPending(
                collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                displayName = displayName,
                mimeType = type.mimeType,
                relativePath = picturesRelativePath,
                nowSeconds = nowSeconds,
            )
        }.onFailure {
            AppLog.w("MediaStore", "Images 表拒绝 RW2，回退到 Downloads: ${it.message}")
        }.getOrNull()
        if (imageUri != null) return PendingFile(uri = imageUri, isDocumentTree = false)

        val downloadUri = insertPending(
            collection = MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            displayName = displayName,
            mimeType = "application/octet-stream",
            relativePath = downloadsRelativePath,
            nowSeconds = nowSeconds,
        ) ?: error("MediaStore RW2 insert 失败")
        return PendingFile(uri = downloadUri, isDocumentTree = false)
    }

    private fun createInDocumentTree(treeUriString: String, displayName: String): Uri {
        val treeUri = Uri.parse(treeUriString)
        val hasWritePermission = resolver.persistedUriPermissions.any { perm ->
            perm.uri == treeUri && perm.isWritePermission
        }
        if (!hasWritePermission) {
            throw IOException("自定义 RAW 目录权限已失效，请在设置或相册中重新选择目录")
        }
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: throw IOException("自定义 RAW 目录无效，请重新选择目录")
        val parentDocUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, treeDocId)
        val docUri = runCatching {
            DocumentsContract.createDocument(
                resolver,
                parentDocUri,
                "application/octet-stream",
                displayName,
            )
        }.getOrElse { error ->
            throw IOException("无法在自定义目录创建 $displayName：${error.message}", error)
        } ?: throw IOException("无法在自定义目录创建 $displayName，请确认目录存在且可写")
        AppLog.d("MediaStore", "在自定义目录创建文件: $displayName -> $docUri")
        return docUri
    }

    private fun insertPending(
        collection: Uri,
        displayName: String,
        mimeType: String,
        relativePath: String,
        nowSeconds: Long,
    ): Uri? {
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, displayName)
            put(MediaStore.MediaColumns.MIME_TYPE, mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relativePath)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
            put(MediaStore.MediaColumns.DATE_ADDED, nowSeconds)
        }
        val uri = resolver.insert(collection, values)
        if (uri != null) {
            AppLog.d("MediaStore", "创建 pending: $displayName ($mimeType) -> $uri")
        }
        return uri
    }

    fun finalize(pending: PendingFile, dateTakenMillis: Long?): Uri {
        if (pending.isDocumentTree) {
            AppLog.d("MediaStore", "自定义目录保存完成: ${pending.uri}")
            return pending.uri
        }
        if (Build.VERSION.SDK_INT < 29) return legacy.publish(pending)
        val uri = pending.uri
        val nowSeconds = System.currentTimeMillis() / 1000
        val isImageUri = uri.toString().startsWith(MediaStore.Images.Media.EXTERNAL_CONTENT_URI.toString())
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.IS_PENDING, 0)
            put(MediaStore.MediaColumns.DATE_MODIFIED, nowSeconds)
            if (isImageUri && dateTakenMillis != null && dateTakenMillis > 0) {
                put(MediaStore.Images.Media.DATE_TAKEN, dateTakenMillis)
            }
        }
        val updated = runCatching {
            resolver.update(uri, values, null, null)
        }.getOrElse { error ->
            AppLog.w("MediaStore", "带 DATE_TAKEN 完成保存失败，改用基础字段: ${error.message}")
            val fallback = ContentValues().apply {
                put(MediaStore.MediaColumns.IS_PENDING, 0)
                put(MediaStore.MediaColumns.DATE_MODIFIED, nowSeconds)
            }
            resolver.update(uri, fallback, null, null)
        }
        if (updated == 0) throw IOException("无法发布照片")
        return uri
    }

    fun openOutputStream(pending: PendingFile): java.io.OutputStream? =
        if (pending.isDocumentTree) {
            resolver.openOutputStream(pending.uri, "w")
        } else {
            resolver.openOutputStream(pending.uri)
        }

    fun reclaim(job: camferry.ImportRecord) {
        val uri = Uri.parse(job.pending)
        when {
            job.tree -> {
                if (job.written < 0 && android.provider.DocumentsContract.isDocumentUri(context, uri)) {
                    try {
                        check(DocumentsContract.deleteDocument(resolver, uri)) { "未能清理未完成文档" }
                    } catch (_: java.io.FileNotFoundException) { }
                }
            }
            uri.scheme == "file" -> {
                val file = File(requireNotNull(uri.path))
                require(file.name.startsWith(".import-") && file.name.endsWith(".part"))
                if (file.exists()) check(file.delete())
            }
            Build.VERSION.SDK_INT >= 29 -> {
                require(uri.authority == MediaStore.AUTHORITY)
                resolver.delete(uri, "is_pending=1 AND owner_package_name=?", arrayOf(context.packageName))
            }
        }
    }

    fun delete(pending: PendingFile) {
        if (pending.destination != null) {
            File(requireNotNull(pending.uri.path)).delete()
        } else if (pending.isDocumentTree) {
            runCatching { DocumentsContract.deleteDocument(resolver, pending.uri) }
                .onFailure { AppLog.w("MediaStore", "删除自定义目录文件失败: ${pending.uri} ${it.message}") }
        } else {
            runCatching { resolver.delete(pending.uri, null, null) }
                .onFailure { AppLog.w("MediaStore", "删除失败: ${pending.uri} ${it.message}") }
        }
    }

    fun findByName(
        displayName: String,
        type: DownloadFileType = DownloadFileType.JPG,
        rawTreeUri: String? = null,
    ): Uri? {
        if (type == DownloadFileType.RW2 && !rawTreeUri.isNullOrBlank()) {
            return findInDocumentTree(rawTreeUri, displayName)
        }
        if (Build.VERSION.SDK_INT < 29) {
            return legacy.files().firstOrNull { it.name.equals(displayName, true) }?.let(legacy::uri)
        }
        findInCollection(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, displayName)?.let { return it }
        if (type == DownloadFileType.RW2) {
            return findInCollection(MediaStore.Downloads.EXTERNAL_CONTENT_URI, displayName)
        }
        return null
    }

    private fun findInDocumentTree(treeUriString: String, displayName: String): Uri? {
        val treeUri = Uri.parse(treeUriString)
        val treeDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
            ?: return null
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, treeDocId)
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_SIZE,
        )
        return runCatching {
            resolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DOCUMENT_ID)
                val nameCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_DISPLAY_NAME)
                val sizeCol = cursor.getColumnIndex(DocumentsContract.Document.COLUMN_SIZE)
                if (idCol < 0 || nameCol < 0) return@use null
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol) ?: continue
                    val size = if (sizeCol >= 0) cursor.getLong(sizeCol) else 1L
                    if (name.equals(displayName, ignoreCase = true) && size > 0L) {
                        val docId = cursor.getString(idCol) ?: continue
                        return@use DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                    }
                }
                null
            }
        }.getOrNull()
    }

    /**
     * Bulk query all finalized JPG files in Pictures/GX85Sync in a single ContentResolver call.
     * Returns map of uppercase displayName -> content Uri.
     */
    fun listSavedJpgUrisByName(): Map<String, Uri> {
        if (Build.VERSION.SDK_INT < 29) {
            return legacy.files().filter {
                it.extension.equals("jpg", true) || it.extension.equals("jpeg", true)
            }.associate { it.name.uppercase(Locale.US) to legacy.uri(it) }
        }
        val collection = MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val projection = arrayOf(
            MediaStore.MediaColumns._ID,
            MediaStore.MediaColumns.DISPLAY_NAME,
        )
        val selection = "${MediaStore.MediaColumns.RELATIVE_PATH} LIKE ? AND " +
            "${MediaStore.MediaColumns.IS_PENDING}=0"
        val args = arrayOf("$picturesRelativePath%")
        val result = HashMap<String, Uri>()
        runCatching {
            resolver.query(collection, projection, selection, args, null)?.use { cursor ->
                val idCol = cursor.getColumnIndex(MediaStore.MediaColumns._ID)
                val nameCol = cursor.getColumnIndex(MediaStore.MediaColumns.DISPLAY_NAME)
                if (idCol < 0 || nameCol < 0) return@use
                while (cursor.moveToNext()) {
                    val name = cursor.getString(nameCol) ?: continue
                    if (name.endsWith(".jpg", ignoreCase = true) || name.endsWith(".jpeg", ignoreCase = true)) {
                        val id = cursor.getLong(idCol)
                        result[name.uppercase(Locale.US)] = ContentUris.withAppendedId(collection, id)
                    }
                }
            }
        }
        return result
    }

    private fun findInCollection(collection: Uri, displayName: String): Uri? {
        val projection = arrayOf(MediaStore.MediaColumns._ID)
        val selection = "${MediaStore.MediaColumns.DISPLAY_NAME}=? AND " +
            "${MediaStore.MediaColumns.IS_PENDING}=0"
        return runCatching {
            resolver.query(
                collection,
                projection,
                selection,
                arrayOf(displayName),
                "${MediaStore.MediaColumns.DATE_ADDED} DESC",
            )?.use { cursor ->
                if (!cursor.moveToFirst()) return@use null
                val id = cursor.getLong(cursor.getColumnIndexOrThrow(MediaStore.MediaColumns._ID))
                ContentUris.withAppendedId(collection, id)
            }
        }.getOrNull()
    }

    fun verifyJpeg(uri: Uri): Boolean {
        return runCatching {
            resolver.openInputStream(uri)?.use { input ->
                val header = ByteArray(3)
                if (input.read(header) != 3) return@use false
                header[0] == 0xFF.toByte() &&
                    header[1] == 0xD8.toByte() &&
                    header[2] == 0xFF.toByte()
            } ?: false
        }.getOrDefault(false)
    }

    fun readExifDateTaken(uri: Uri): Long? {
        return runCatching {
            resolver.openInputStream(uri)?.use { input ->
                val exif = ExifInterface(input)
                val raw = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
                    ?: return@use null
                val formatter = SimpleDateFormat("yyyy:MM:dd HH:mm:ss", Locale.US).apply {
                    timeZone = TimeZone.getDefault()
                    isLenient = false
                }
                formatter.parse(raw)?.time
            }
        }.getOrNull()
    }

}
