package com.kitsch.gx85sync.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.ContextCompat
import com.kitsch.gx85sync.core.AppLog
import camferry.*
import kotlinx.coroutines.CancellationException
import com.kitsch.gx85sync.protocol.CameraHttpException
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.protocol.MediaItem
import com.kitsch.gx85sync.service.DownloadService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    SAVED,
    FAILED,
    UNSUPPORTED,
}

data class DownloadKey(
    val itemId: String,
    val fileType: DownloadFileType,
)

data class DownloadState(
    val status: DownloadStatus,
    val bytesRead: Long = 0,
    val totalBytes: Long = -1,
    val uri: Uri? = null,
    val error: String? = null,
)

data class QueueProgress(
    val running: Boolean = false,
    val remaining: Int = 0,
    val currentTitle: String? = null,
    val currentBytes: Long = 0,
    val currentTotal: Long = -1,
)

private class DownloadTask(
    val key: DownloadKey,
    val label: String,
    val displayName: String,
    val expectedSize: Long?,
    val record: ImportRecord,
    val session: Session,
    val open: suspend () -> Transfer,
)

class DownloadRepository(
    context: Context,
    private val settingsStore: SettingsStore,
    private val mediaStore: MediaStoreWriter,
    private val currentSession: () -> Session?,
    private val ensureNetwork: suspend () -> Boolean,
) {
    private val appContext = context.applicationContext
    private val journal = ImportJournal(java.io.File(appContext.noBackupFilesDir, "imports"))
    private val pending = LinkedHashSet<DownloadTask>()
    private val pendingLock = Any()
    private val _states = MutableStateFlow<Map<DownloadKey, DownloadState>>(emptyMap())
    val states: StateFlow<Map<DownloadKey, DownloadState>> = _states.asStateFlow()
    private val _queue = MutableStateFlow(QueueProgress())
    private val _published = MutableStateFlow(0L)
    val published = _published.asStateFlow()
    val queue: StateFlow<QueueProgress> = _queue.asStateFlow()
    private val mutex = Mutex()
    private val processing = AtomicBoolean(false)

    fun enqueue(items: List<MediaItem>, format: DownloadFormat = DownloadFormat.JPG) {
        val session = currentSession() ?: return
        val source = session.source
        val tasks = items.flatMap { item ->
            item.availableTypes(format).map { type ->
                val resource = ResourceKey(source, "", item.remoteId, item.generation, type.extension)
                require(resource.mediaId() == item.id) { "相机已切换，请刷新相册" }
                val record = ImportRecord(resource, type.extension, session.origin.fileName(item.id,type.extension),
                    "${item.title}.${type.extension}", null, item.id, true)
                task(record, session)
            }
        }
        submit(tasks)
    }

    fun enqueue(session: Session, asset: Asset): DownloadKey = enqueueAssets(session,listOf(asset)).single()

    fun enqueueAssets(session: Session, assets: List<Asset>): List<DownloadKey> {
        val tasks = assets.distinctBy { it.key }.map { asset ->
            require(asset.canImport() && session.source == asset.key.source)
            val type = DownloadFileType.entries.first { it.extension == asset.deliveredFormat }
            val id = asset.key.digest()
            val name = session.origin.fileName(id,type.extension)
            task(ImportRecord(asset.key, type.extension, name, name, asset.size, id, false),session)
        }
        submit(tasks)
        return tasks.map { it.key }
    }

    private fun task(job: ImportRecord, session: Session): DownloadTask {
        require(job.resource.source == session.source)
        val key = DownloadKey(job.itemId, DownloadFileType.valueOf(job.format))
        return DownloadTask(key, job.label, job.name, job.size, job, session) {
            session.open(job.resource, 0)
        }
    }

    suspend fun recover(session: Session) = withContext(Dispatchers.IO) {
        if (session.identityScope == IdentityScope.SESSION) {
            mutex.withLock {
                for (expired in journal.expiredSessions(session.source)) {
                    if (synchronized(pendingLock) { pending.any { it.record.resource == expired.resource } }) continue
                    try {
                        if (expired.pending.isNotEmpty()) mediaStore.reclaim(expired)
                        journal.finish(expired.resource)
                    } catch (e: Exception) {
                        AppLog.w("Download", "旧会话的临时输出暂时无法清理")
                    }
                }
            }
            return@withContext
        }
        val jobs = journal.records(session.source)
        if (jobs.isNotEmpty()) {
            AppLog.d("Download", "恢复 ${jobs.size} 个任务")
            submit(jobs.map { task(it, session) })
        }
    }

    val busy: Boolean get() = processing.get() || pendingSize() > 0

    private fun submit(tasks: List<DownloadTask>) {
        synchronized(pendingLock) {
            val accepted = tasks.distinctBy { it.key }.filter {
                val status = _states.value[it.key]?.status
                status == null || status == DownloadStatus.FAILED
            }
            if (accepted.isEmpty()) return
            pending.addAll(accepted)
            accepted.forEach { updateState(it.key, DownloadState(DownloadStatus.QUEUED)) }
        }
        startService()
    }

    fun enqueue(item: MediaItem, format: DownloadFormat = DownloadFormat.JPG) =
        enqueue(listOf(item), format)

    fun clearRawStates() {
        _states.update { current ->
            current.filterKeys { it.fileType != DownloadFileType.RW2 }
        }
    }

    suspend fun processQueue() {
        mutex.withLock {
            if (!processing.compareAndSet(false, true)) return@withLock
            val recorded = mutableSetOf<DownloadKey>()
            val prepared = mutableSetOf<ResourceKey>()
            try {
                while (true) {
                    val batch = synchronized(pendingLock) { pending.toList() }
                    if (batch.isEmpty()) break
                    batch.forEach { queued ->
                        if (queued.record.pending.isEmpty() && queued.key !in recorded) {
                            try {
                                journal.store(queued.record)
                                recorded.add(queued.key)
                            } catch (error: IOException) {
                                synchronized(pendingLock) { pending.remove(queued) }
                                updateState(queued.key, DownloadState(DownloadStatus.FAILED, error = "无法保存下载任务"))
                            }
                        }
                    }
                    for ((session, tasks) in batch.filter { prepared.add(it.record.resource) }.groupBy { it.session }) {
                        try {
                            session.prepare(tasks.map { it.record.resource })
                        } catch (cancel: CancellationException) { throw cancel }
                        catch (e: Exception) { AppLog.w("Download", "无法批量准备，按单个文件重试") }
                    }
                    val task = synchronized(pendingLock) {
                        pending.firstOrNull()?.also { pending.remove(it) }
                    } ?: break
                    try {
                        val job = task.record
                        if (job.pending.isNotEmpty()) mediaStore.reclaim(job)
                        journal.store(job.copy(pending = "", tree = false, written = -1))
                        downloadTask(task)
                        if (_states.value[task.key]?.status == DownloadStatus.SAVED ||
                            task.session.identityScope == IdentityScope.SESSION) journal.finish(job.resource)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        updateState(task.key, DownloadState(DownloadStatus.FAILED, error = failure.message))
                    }
                }
            } finally {
                processing.set(false)
                _queue.update {
                    it.copy(
                        running = false,
                        remaining = pendingSize(),
                        currentTitle = null,
                        currentBytes = 0,
                        currentTotal = -1,
                    )
                }
                if (pendingSize() > 0) {
                    startService()
                }
            }
        }
    }

    private suspend fun downloadTask(task: DownloadTask) {
        val key = task.key
        val fileType = key.fileType
        val displayName = task.displayName
        updateState(key, DownloadState(DownloadStatus.DOWNLOADING))
        _queue.update {
            QueueProgress(
                running = true,
                remaining = pendingSize() + 1,
                currentTitle = task.label,
                currentBytes = 0,
                currentTotal = -1,
            )
        }
        AppLog.d("Download", "开始 ${task.label}")

        val rawTreeUri = if (fileType == DownloadFileType.RW2) {
            runCatching { settingsStore.rawTreeUri.first() }.getOrNull()
        } else {
            null
        }
        val downloadedIds = runCatching {
            when (fileType) {
                DownloadFileType.JPG -> settingsStore.downloadedIds.first()
                DownloadFileType.RW2 -> settingsStore.downloadedRawIds.first()
            }
        }.getOrDefault(emptySet())
        val existing = mediaStore.findByName(displayName, fileType, rawTreeUri)
        if (existing != null || key.itemId in downloadedIds) {
            updateState(
                key,
                DownloadState(DownloadStatus.SAVED, uri = existing),
            )
            return
        }

        var attempt = 0
        while (true) {
            if (task.record.camera && !ensureNetwork()) {
                updateState(
                    key,
                    DownloadState(
                        DownloadStatus.FAILED,
                        error = "相机 Wi-Fi 已断开，请重新连接 GX85-xxxx 后重试",
                    ),
                )
                AppLog.w("Download", "相机 Wi-Fi 已断开，停止 ${task.label}")
                return
            }
            try {
                val uri = downloadOnce(task, rawTreeUri)
                _published.update { it + 1 }
                updateState(key, DownloadState(DownloadStatus.SAVED, uri = uri))
                if (task.session.identityScope != IdentityScope.SESSION) settingsStore.markDownloaded(key.itemId, fileType)
                AppLog.d("Download", "完成 ${task.label} -> $uri")
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: CameraHttpException) {
                if (e.statusCode == 404) {
                    updateState(
                        key,
                        DownloadState(
                            DownloadStatus.FAILED,
                            error = "相机拒绝下载（可能是其他相机照片或文件已删除）",
                        ),
                    )
                    AppLog.w("Download", "404 ${task.label}")
                    return
                }
                attempt++
                if (attempt >= 3) {
                    updateState(
                        key,
                        DownloadState(DownloadStatus.FAILED, error = e.message ?: "下载失败"),
                    )
                    return
                }
                delay(1000L * attempt)
            } catch (e: Exception) {
                attempt++
                AppLog.w("Download", "失败 ${task.label} attempt=$attempt: ${e.message}")
                if (attempt >= 3) {
                    updateState(
                        key,
                        DownloadState(DownloadStatus.FAILED, error = e.message ?: "下载失败"),
                    )
                    return
                }
                delay(1000L * attempt)
            }
        }
    }

    private suspend fun downloadOnce(
        task: DownloadTask,
        rawTreeUri: String?,
    ): Uri = withContext(Dispatchers.IO) {
        val key = task.key
        val fileType = key.fileType
        val displayName = task.displayName
        var pendingFile: PendingFile? = null
        try {
            task.open().use { transfer ->
                require(transfer.start == 0L)
                if (transfer.total != null && task.expectedSize != null && transfer.total != task.expectedSize) {
                    throw IOException("资源长度已变化，请刷新相册")
                }
                val totalBytes = transfer.total ?: task.expectedSize ?: -1L
                val headerDateTaken = transfer.capturedAt
                pendingFile = mediaStore.createPending(displayName, fileType, rawTreeUri)
                journal.store(task.record.copy(pending = pendingFile!!.uri.toString(), tree = pendingFile!!.isDocumentTree,
                    written = -1))
                val output = mediaStore.openOutputStream(pendingFile!!)
                    ?: throw IOException("无法打开输出流")
                var bytes = 0L
                var lastNotify = 0L
                val header = ByteArray(4)
                var headerRead = 0
                updateState(
                    key,
                    DownloadState(
                        status = DownloadStatus.DOWNLOADING,
                        bytesRead = 0,
                        totalBytes = totalBytes,
                    ),
                )
                val input = transfer.stream
                run {
                    output.use { out ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read <= 0) break
                            if (headerRead < header.size) {
                                val copy = minOf(header.size - headerRead, read)
                                System.arraycopy(buffer, 0, header, headerRead, copy)
                                headerRead += copy
                            }
                            out.write(buffer, 0, read)
                            bytes += read
                            if (bytes - lastNotify >= 256 * 1024 || (totalBytes > 0 && bytes >= totalBytes)) {
                                lastNotify = bytes
                                _queue.update {
                                    it.copy(currentBytes = bytes, currentTotal = totalBytes)
                                }
                                updateState(
                                    key,
                                    DownloadState(
                                        status = DownloadStatus.DOWNLOADING,
                                        bytesRead = bytes,
                                        totalBytes = totalBytes,
                                    ),
                                )
                            }
                        }
                        out.flush()
                    }
                }
                if (!matchesTransferSize(task.expectedSize, transfer.total, bytes)) throw IOException("传输长度不符")
                if (!isValidFileHeader(fileType, header, headerRead, bytes)) {
                    throw IOException("下载内容不是有效 ${fileType.label}（$bytes bytes）")
                }
                val dateTaken = when (fileType) {
                    DownloadFileType.JPG -> mediaStore.readExifDateTaken(pendingFile!!.uri) ?: headerDateTaken
                    DownloadFileType.RW2 -> headerDateTaken ?: mediaStore.readExifDateTaken(pendingFile!!.uri)
                }
                if (pendingFile!!.isDocumentTree) journal.store(task.record.copy(
                    pending = pendingFile!!.uri.toString(), tree = true, written = bytes))
                return@withContext mediaStore.finalize(pendingFile!!, dateTaken)
            }
        } catch (e: Exception) {
            pendingFile?.let { mediaStore.delete(it) }
            throw e
        }
    }

    private fun updateState(key: DownloadKey, state: DownloadState) {
        _states.update { it + (key to state) }
    }

    private fun pendingSize(): Int = synchronized(pendingLock) { pending.size }

    private fun startService() {
        val intent = Intent(appContext, DownloadService::class.java)
        runCatching {
            ContextCompat.startForegroundService(appContext, intent)
        }.onFailure { AppLog.w("Download", "启动下载服务失败: ${it.message}") }
    }

    companion object {
        fun isValidFileHeader(
            fileType: DownloadFileType,
            header: ByteArray,
            headerRead: Int,
            totalBytes: Long,
        ): Boolean = when (fileType) {
            DownloadFileType.JPG -> headerRead >= 3 &&
                totalBytes >= 1000 &&
                header[0] == 0xFF.toByte() &&
                header[1] == 0xD8.toByte() &&
                header[2] == 0xFF.toByte()

            DownloadFileType.RW2 -> headerRead >= 4 &&
                totalBytes >= 10_000 &&
                header[0] == 0x49.toByte() &&
                header[1] == 0x49.toByte() &&
                header[2] == 0x55.toByte() &&
                header[3] == 0x00.toByte()
        }
    }
}
