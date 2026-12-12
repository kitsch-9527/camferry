package com.kitsch.gx85sync.data

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Environment
import androidx.core.content.FileProvider
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.protocol.Gx85Defaults
import java.io.File
import java.io.IOException
import java.nio.file.Files

@Suppress("DEPRECATION")
internal class LegacyPictures(private val context: Context) {
    private val directory = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),
        Gx85Defaults.GALLERY_ALBUM,
    )

    fun files(): List<File> = directory.listFiles().orEmpty().filter {
        !it.isHidden && it.isFile && it.length() > 0
    }

    fun uri(file: File): Uri =
        FileProvider.getUriForFile(context, "${context.packageName}.photos", file)

    fun create(name: String): PendingFile {
        require(File(name).name == name)
        if (!directory.isDirectory && !directory.mkdirs()) throw IOException("无法创建相册目录")
        val destination = File(directory, name)
        val temp = File.createTempFile(".import-", ".part", directory)
        return PendingFile(Uri.fromFile(temp), false, destination)
    }

    fun publish(pending: PendingFile): Uri {
        val target = requireNotNull(pending.destination)
        val uri = uri(target)
        Files.move(File(requireNotNull(pending.uri.path)).toPath(), target.toPath())
        // Index only complete files. RAW may be unsupported by the system scanner.
        runCatching {
            MediaScannerConnection.scanFile(context, arrayOf(target.path), null, null)
        }.onFailure { AppLog.w("MediaStore", "文件已保存，系统媒体扫描失败") }
        return uri
    }
}
