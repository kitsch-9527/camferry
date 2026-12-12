package com.kitsch.gx85sync.ui.gallery

import android.content.ContentResolver
import android.text.format.Formatter
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.exifinterface.media.ExifInterface
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.data.LocalMediaFile
import com.kitsch.gx85sync.ui.components.*
import java.text.DecimalFormat
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private fun ContentResolver.details(file: LocalMediaFile): Map<String, String> {
    val details = linkedMapOf<String, String>()
    val exif =
        try {
            openInputStream(file.uri)?.use { ExifInterface(it) }
        } catch (_: java.io.IOException) {
            null
        } catch (_: SecurityException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }
    fun tag(key: String) = exif?.getAttribute(key)?.trim()?.takeIf { it.isNotBlank() }
    fun value(key: String) = exif?.getAttributeDouble(key, 0.0)?.takeIf { it.isFinite() && it > 0 }
    val format = DecimalFormat("0.###")
    val width = tag(ExifInterface.TAG_PIXEL_X_DIMENSION) ?: tag(ExifInterface.TAG_IMAGE_WIDTH)
    val height = tag(ExifInterface.TAG_PIXEL_Y_DIMENSION) ?: tag(ExifInterface.TAG_IMAGE_LENGTH)
    if (width != null && height != null) details["分辨率"] = "$width × $height"
    val timestamp =
        tag(ExifInterface.TAG_DATETIME_ORIGINAL)
            ?: file.dateTakenMillis
                ?.takeIf { it > 0 }
                ?.let {
                    DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")
                        .format(Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()))
                }
    timestamp?.let { details["拍摄时间"] = it }
    tag(ExifInterface.TAG_MODEL)?.let { details["相机"] = it }
    tag(ExifInterface.TAG_LENS_MODEL)?.let { details["镜头"] = it }
    value(ExifInterface.TAG_FOCAL_LENGTH)?.let { details["焦距"] = format.format(it) + " mm" }
    value(ExifInterface.TAG_F_NUMBER)?.let { details["光圈"] = "ƒ/" + format.format(it) }
    value(ExifInterface.TAG_EXPOSURE_TIME)?.let {
        details["曝光时间"] =
            if (it < 0.5) "1/" + Math.round(1 / it) + " s" else format.format(it) + " s"
    }
    tag(ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY)?.let { details["ISO"] = it }
    return details
}

@Composable
internal fun PhotoInfoAction(file: LocalMediaFile) {
    var open by remember { mutableStateOf(false) }
    Action(R.drawable.ic_info, "照片信息") { open = true }
    if (!open) return
    val context = LocalContext.current
    val details by
        produceState<Map<String, String>?>(null, file) {
            value = withContext(Dispatchers.IO) { context.contentResolver.details(file) }
        }
    Sheet("照片信息", { open = false }) {
        Text(file.displayName, style = MaterialTheme.typography.titleMedium)
        Text(file.type.name + " · " + Formatter.formatFileSize(context, file.sizeBytes))
        HorizontalDivider()
        val rows = details
        when {
            rows == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
            rows.isEmpty() -> Text("未读取到拍摄信息")
            else ->
                rows.forEach { (label, value) ->
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text(
                            label,
                            Modifier.width(96.dp),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(value, Modifier.weight(1f))
                    }
                }
        }
        PrimaryButton({ open = false }, Modifier.fillMaxWidth()) { Text("完成") }
    }
}
