package com.kitsch.gx85sync.platform

import android.app.*
import android.content.*
import androidx.core.app.NotificationCompat
import com.kitsch.gx85sync.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

/** One verified installer at a time, independent of the current navigation destination. */
class PackageDownload(private val context: Context, private val manager: ComponentManager) {
    data class State(
        val release: Release,
        val percent: Int? = null,
        val ready: Staged? = null,
        val failure: String? = null,
    )

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val current = MutableStateFlow<State?>(null)
    val state = current.asStateFlow()
    private val notifications = context.getSystemService(NotificationManager::class.java)

    fun start(release: Release) {
        if (current.value?.failure == null && current.value != null) return
        current.value = State(release)
        scope.launch {
            try {
                publish(State(release))
                var last = -1
                val apk =
                    manager.download(release) { read, total ->
                        if (total > 0) {
                            val percent = (100.0 * read / total).toInt().coerceIn(0, 100)
                            if (percent != last) {
                                last = percent
                                publish(State(release, percent))
                            }
                        }
                    }
                publish(State(release, 100, apk))
            } catch (error: Exception) {
                publish(State(release, failure = error.message ?: "下载失败"))
            }
        }
    }

    fun dismiss() {
        current.value?.ready?.file?.delete()
        current.value = null
        notifications.cancel(3001)
    }

    private fun publish(next: State) {
        current.value = next
        if (
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED &&
                android.os.Build.VERSION.SDK_INT >= 33
        )
            return
        runCatching {
            val channel = "component_updates"
            notifications.createNotificationChannel(
                NotificationChannel(channel, "应用与插件更新", NotificationManager.IMPORTANCE_LOW)
            )
            val host = next.release.component.isHost
            val intent =
                Intent(context, MainActivity::class.java)
                    .setAction(MainActivity.SHOW_TASK)
                    .putExtra("batch", if (host) -1L else -2L)
                    .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            val builder =
                NotificationCompat.Builder(context, channel)
                    .setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(if (host) "影渡 应用更新" else "影渡 插件更新")
                    .setContentIntent(
                        PendingIntent.getActivity(
                            context,
                            3001,
                            intent,
                            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                        )
                    )
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(true)
            when {
                next.ready != null -> builder.setContentText("安装包已验证，点按继续安装")
                next.failure != null -> builder.setContentText("下载失败，点按重试")
                else ->
                    builder
                        .setContentText("正在下载 " + (next.percent?.let { "$it%" } ?: ""))
                        .setProgress(100, next.percent ?: 0, next.percent == null)
            }
            notifications.notify(3001, builder.build())
        }
    }
}
