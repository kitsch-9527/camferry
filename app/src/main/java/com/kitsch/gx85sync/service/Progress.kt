package com.kitsch.gx85sync.service

import com.kitsch.gx85sync.data.QueueProgress
import java.util.Locale

internal fun QueueProgress.percent(): Int =
    if (currentTotal <= 0) -1 else (currentBytes.toDouble() / currentTotal * 100).toInt().coerceIn(0,100)

internal fun QueueProgress.notificationText(): String {
    if (!running) return "正在准备下载"
    fun size(bytes: Long) = String.format(Locale.US, "%.1f", bytes / 1048576.0)
    val label = currentTitle ?: "照片"
    return if (currentTotal > 0) "$label · ${percent()}% · ${size(currentBytes)}/${size(currentTotal)} MiB"
    else "$label · 已接收 ${size(currentBytes)} MiB"
}
