package com.kitsch.gx85sync.service

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.kitsch.gx85sync.Gx85SyncApp
import com.kitsch.gx85sync.MainActivity
import com.kitsch.gx85sync.data.DownloadRepository
import com.kitsch.gx85sync.data.DownloadStatus
import com.kitsch.gx85sync.data.QueueProgress
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var previous =
        emptyMap<com.kitsch.gx85sync.data.DownloadKey, com.kitsch.gx85sync.data.DownloadState>()
    private var latestStart = 0
    private var notificationJob: Job? = null

    private val repository: DownloadRepository
        get() = (application as Gx85SyncApp).container.downloadRepository

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val id = intent?.getLongExtra("batch", 0L) ?: 0L
        when (intent?.action) {
            "cancel" -> repository.cancel(id)
            "retry" ->
                runCatching { repository.retryFailed(id) }
                    .onFailure {
                        android.widget.Toast.makeText(
                                this,
                                it.message ?: "请重新连接相机",
                                android.widget.Toast.LENGTH_LONG,
                            )
                            .show()
                    }
        }
        latestStart = startId
        startForegroundCompat(buildNotification(repository.queue.value))
        if (notificationJob == null) {
            getSystemService(NotificationManager::class.java).cancel(COMPLETE_NOTIFICATION_ID)
            previous =
                repository.states.value.filterValues {
                    it.status == DownloadStatus.SAVED || it.status == DownloadStatus.FAILED
                }
            notificationJob =
                scope.launch {
                    repository.queue.collect { progress ->
                        if (progress.running) {
                            updateNotification(progress)
                            delay(500)
                        }
                    }
                }
        }
        scope.launch {
            repository.processQueue()
            withContext(Dispatchers.Main) {
                if (latestStart != startId || repository.busy) return@withContext
                val notifier = notificationJob
                notificationJob = null
                notifier?.cancelAndJoin()
                if (latestStart != startId) return@withContext
                stopForeground(STOP_FOREGROUND_REMOVE)
                postCompletionNotification()
                stopSelfResult(startId)
            }
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    private fun startForegroundCompat(notification: Notification) {
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC,
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createChannel() {
        val manager = getSystemService(NotificationManager::class.java)
        val channel =
            NotificationChannel(CHANNEL_ID, "相册导入", NotificationManager.IMPORTANCE_LOW).apply {
                description = "从相机导入照片"
                setShowBadge(false)
            }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(progress: QueueProgress): Notification {
        val batch = repository.batches.value.lastOrNull { it.active }
        val percent = progress.percent()
        val title = progress.notificationText()
        val builder =
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(
                    "影渡 · 正在导入" +
                        if (progress.remaining > 1) " · 剩余 ${progress.remaining} 个文件" else ""
                )
                .setCategory(NotificationCompat.CATEGORY_PROGRESS)
                .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
                .setSilent(true)
                .setContentText(
                    if (batch == null) title else "已保存 ${batch.saved}/${batch.files.size} · $title"
                )
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(contentIntent())
        if (batch != null)
            builder.addAction(android.R.drawable.ic_delete, "取消导入", command("cancel", batch.id))
        if (percent >= 0) {
            builder.setProgress(100, percent, false)
        } else {
            builder.setProgress(0, 0, true)
        }
        return builder.build()
    }

    private fun postCompletionNotification() {
        val states = repository.states.value.filter { (key, state) -> previous[key] !== state }
        val savedCount =
            states.values.count { it.status == com.kitsch.gx85sync.data.DownloadStatus.SAVED }
        val failedCount =
            states.values.count { it.status == com.kitsch.gx85sync.data.DownloadStatus.FAILED }
        val text =
            when {
                failedCount > 0 && savedCount > 0 -> "已导入 $savedCount 个文件，$failedCount 个失败"
                failedCount > 0 -> "导入失败（$failedCount 个文件）"
                savedCount > 0 -> "已完成导入（共 $savedCount 个文件）"
                else -> "导入队列已结束"
            }
        val builder =
            NotificationCompat.Builder(this, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.stat_sys_download_done)
                .setContentTitle("影渡 导入完成")
                .setContentText(text)
                .setAutoCancel(true)
                .setContentIntent(contentIntent())
        repository.batches.value
            .firstOrNull()
            ?.takeIf { it.failed > 0 }
            ?.let {
                builder.addAction(
                    android.R.drawable.stat_sys_download,
                    "重试失败项",
                    command("retry", it.id),
                )
            }
        notifyIfAllowed(COMPLETE_NOTIFICATION_ID, builder.build())
    }

    private fun updateNotification(progress: QueueProgress) {
        notifyIfAllowed(NOTIFICATION_ID, buildNotification(progress))
    }

    private fun notifyIfAllowed(id: Int, notification: Notification) {
        if (
            Build.VERSION.SDK_INT >= 33 &&
                checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED
        )
            return
        runCatching { NotificationManagerCompat.from(this).notify(id, notification) }
    }

    private fun command(action: String, id: Long) =
        PendingIntent.getForegroundService(
            this,
            id.hashCode(),
            Intent(this, DownloadService::class.java).setAction(action).putExtra("batch", id),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    private fun contentIntent(): PendingIntent {
        val intent =
            Intent(this, MainActivity::class.java).apply {
                action = MainActivity.SHOW_TASK
                val batches = repository.batches.value
                putExtra(
                    "batch",
                    (batches.lastOrNull { it.active } ?: batches.firstOrNull())?.id ?: 0L,
                )
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
        return PendingIntent.getActivity(
            this,
            0,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val CHANNEL_ID = "gx85_downloads"
        private const val NOTIFICATION_ID = 1001
        private const val COMPLETE_NOTIFICATION_ID = 1002
    }
}
