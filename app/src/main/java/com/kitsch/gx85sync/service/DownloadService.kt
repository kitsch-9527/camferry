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
import com.kitsch.gx85sync.data.QueueProgress
import com.kitsch.gx85sync.data.DownloadRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var workerJob: Job? = null
    private var notificationJob: Job? = null

    private val repository: DownloadRepository
        get() = (application as Gx85SyncApp).container.downloadRepository

    override fun onCreate() {
        super.onCreate()
        createChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundCompat(buildNotification(repository.queue.value))
        if (notificationJob == null) {
            notificationJob = scope.launch {
                repository.queue.collect { progress ->
                    updateNotification(progress)
                }
            }
        }
        if (workerJob?.isActive != true) {
            workerJob = scope.launch {
                repository.processQueue()
                withContext(Dispatchers.Main) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    postCompletionNotification()
                    stopSelfResult(startId)
                }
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
        val channel = NotificationChannel(
            CHANNEL_ID,
            "相册同步",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "从相机导入照片"
            setShowBadge(false)
        }
        manager.createNotificationChannel(channel)
    }

    private fun buildNotification(progress: QueueProgress): Notification {
        val percent = if (progress.currentTotal > 0) {
            ((progress.currentBytes * 100) / progress.currentTotal).coerceIn(0, 100).toInt()
        } else {
            -1
        }
        val title = if (progress.running) {
            val current = progress.currentTitle ?: "照片"
            val pctText = if (percent >= 0) " $percent%" else ""
            val mbText = if (progress.currentTotal > 0) {
                String.format(
                    java.util.Locale.US,
                    " (%.1f/%.1f MB)",
                    progress.currentBytes / (1024.0 * 1024.0),
                    progress.currentTotal / (1024.0 * 1024.0),
                )
            } else {
                ""
            }
            "正在同步 ${current}${pctText}${mbText} · 剩余 ${progress.remaining}"
        } else {
            "准备下载照片"
        }
        val builder = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle("CamFerry 同步中")
            .setContentText(title)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(contentIntent())
        if (percent >= 0) {
            builder.setProgress(100, percent, false)
        } else {
            builder.setProgress(0, 0, progress.running)
        }
        return builder.build()
    }

    private fun postCompletionNotification() {
        val states = repository.states.value
        val savedCount = states.values.count { it.status == com.kitsch.gx85sync.data.DownloadStatus.SAVED }
        val failedCount = states.values.count { it.status == com.kitsch.gx85sync.data.DownloadStatus.FAILED }
        val text = when {
            failedCount > 0 && savedCount > 0 -> "已同步 $savedCount 个文件，$failedCount 个失败"
            failedCount > 0 -> "同步失败（$failedCount 个文件）"
            savedCount > 0 -> "已完成同步（共 $savedCount 个文件）"
            else -> "同步队列已结束"
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("CamFerry 同步完成")
            .setContentText(text)
            .setAutoCancel(true)
            .setContentIntent(contentIntent())
            .build()
        notifyIfAllowed(COMPLETE_NOTIFICATION_ID, notification)
    }

    private fun updateNotification(progress: QueueProgress) {
        notifyIfAllowed(NOTIFICATION_ID, buildNotification(progress))
    }

    private fun notifyIfAllowed(id: Int, notification: Notification) {
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) return
        runCatching { NotificationManagerCompat.from(this).notify(id, notification) }
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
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
