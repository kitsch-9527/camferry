package com.kitsch.gx85sync.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import camferry.*
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.service.DownloadService
import java.io.IOException
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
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

enum class DownloadStatus {
    QUEUED,
    DOWNLOADING,
    SAVED,
    FAILED,
    UNSUPPORTED,
    CANCELLED,
}

data class DownloadKey(val itemId: String, val fileType: DownloadFileType)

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

data class ImportBatch(
    val id: Long,
    val files: Map<DownloadKey, String>,
    val states: Map<DownloadKey, DownloadState>,
) {
    val active
        get() =
            states.values.any {
                it.status == DownloadStatus.QUEUED || it.status == DownloadStatus.DOWNLOADING
            }

    val saved
        get() = states.values.count { it.status == DownloadStatus.SAVED }

    val failed
        get() = states.values.count { it.status == DownloadStatus.FAILED }

    val progress: Float
        get() {
            if (files.isEmpty()) return 0f
            val current = states.values.firstOrNull { it.status == DownloadStatus.DOWNLOADING }
            val fraction = current?.takeIf { it.totalBytes > 0 }
                ?.let { it.bytesRead.toFloat() / it.totalBytes } ?: 0f
            return ((saved + failed + cancelled + fraction) / files.size).coerceIn(0f, 1f)
        }

    val cancelled
        get() = states.values.count { it.status == DownloadStatus.CANCELLED }
}

private class DownloadTask(
    val key: DownloadKey,
    val label: String,
    val displayName: String,
    val expectedSize: Long?,
    val record: ImportRecord,
    val session: Session,
    var redownload: Boolean = false,
    val open: suspend () -> Transfer,
)

class DownloadRepository(
    context: Context,
    private val settingsStore: SettingsStore,
    private val mediaStore: MediaStoreWriter,
    private val currentSession: () -> Session?,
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

    private val _batches = MutableStateFlow<List<ImportBatch>>(emptyList())
    val batches = _batches.asStateFlow()
    private val owners = java.util.concurrent.ConcurrentHashMap<DownloadKey, Long>()
    private val cancellations = java.util.concurrent.ConcurrentHashMap.newKeySet<Long>()

    private data class Retry(
        val key: DownloadKey,
        val record: ImportRecord,
        val redownload: Boolean,
    )

    private val retryTasks = mutableMapOf<Long, List<Retry>>()
    private var counter = System.currentTimeMillis()

    fun cancel(id: Long) {
        if (_batches.value.any { it.id == id && it.active }) cancellations.add(id)
    }

    fun retryFailed(id: Long) {
        synchronized(pendingLock) {
            val batch = _batches.value.find { it.id == id } ?: return
            val failed =
                retryTasks[id].orEmpty().filter {
                    batch.states[it.key]?.status == DownloadStatus.FAILED &&
                        _states.value[it.key]?.status == DownloadStatus.FAILED
                }
            require(failed.isNotEmpty()) { "这些文件已重试或已保存" }
            val tasks =
                failed.map { previous ->
                    val session = currentSession()
                    require(session != null && session.source == previous.record.resource.source) {
                        "请重新连接原相机"
                    }
                    task(previous.record, session).apply { redownload = previous.redownload }
                }
            submit(tasks)
        }
    }

    fun clearSaved() {
        _states.update { states -> states.filterValues { it.status != DownloadStatus.SAVED } }
    }

    fun enqueue(session: Session, asset: Asset): DownloadKey =
        enqueueAssets(session, listOf(asset)).single()

    fun enqueueAssets(
        session: Session,
        assets: List<Asset>,
        redownload: Boolean = false,
    ): List<DownloadKey> {
        val tasks =
            assets
                .distinctBy { it.key }
                .map { asset ->
                    require(session.source == asset.key.source)
                    val type = requireNotNull(asset.importType())
                    val id = asset.importId()
                    val name = session.origin.fileName(id, type.extension)
                    task(
                            ImportRecord(
                                asset.key,
                                type.extension,
                                name,
                                name,
                                asset.size,
                                id,
                            ),
                            session,
                        )
                        .apply { this.redownload = redownload }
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

    suspend fun recover(session: Session) =
        withContext(Dispatchers.IO) {
            if (session.identityScope != IdentityScope.STABLE) {
                mutex.withLock {
                    for (expired in journal.expiredSessions(session.source)) {
                        if (
                            synchronized(pendingLock) {
                                pending.any { it.record.resource == expired.resource }
                            }
                        )
                            continue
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

    val busy: Boolean
        get() = processing.get() || pendingSize() > 0

    private fun submit(tasks: List<DownloadTask>) {
        synchronized(pendingLock) {
            val accepted =
                tasks
                    .distinctBy { it.key }
                    .filter {
                        val status = _states.value[it.key]?.status
                        status == null ||
                            status == DownloadStatus.FAILED ||
                            status == DownloadStatus.CANCELLED ||
                            (it.redownload && status == DownloadStatus.SAVED)
                    }
            if (accepted.isEmpty()) return
            val id = ++counter
            val batch =
                ImportBatch(
                    id,
                    accepted.associate { it.key to it.label },
                    accepted.associate { it.key to DownloadState(DownloadStatus.QUEUED) },
                )
            accepted.forEach { owners[it.key] = id }
            retryTasks[id] = accepted.map { Retry(it.key, it.record, it.redownload) }
            _batches.update { all ->
                listOf(batch) + all.filterIndexed { index, item -> index < 49 || item.active }
            }
            retryTasks.keys.retainAll(_batches.value.map { it.id }.toSet())
            cancellations.retainAll(retryTasks.keys)
            pending.addAll(accepted)
            _states.update { it + batch.states }
        }
        startService()
    }

    fun clearRawStates() {
        _states.update { current ->
            current.filterKeys {
                !it.fileType.isRaw ||
                    current[it]?.status in setOf(DownloadStatus.DOWNLOADING, DownloadStatus.QUEUED)
            }
        }
    }

    private class ImportReport(val session: Session) {
        var total = 0
        var saved = 0
        var failed = false
        var cancelled = false

        fun send(event: ImportEvent) {
            try {
                session.notifyImport(event, total, saved)
            } catch (error: Exception) {
                AppLog.w("Download", "设备未确认导入状态 $event")
            }
        }

        fun finish() = send(when {
            cancelled -> ImportEvent.CANCELLED
            failed || saved < total -> ImportEvent.FAILED
            else -> ImportEvent.COMPLETE
        })
    }

    suspend fun processQueue() {
        mutex.withLock {
            if (!processing.compareAndSet(false, true)) return@withLock
            val recorded = mutableSetOf<DownloadKey>()
            val reports = mutableMapOf<Session, ImportReport>()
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
                                updateState(
                                    queued.key,
                                    DownloadState(DownloadStatus.FAILED, error = "无法保存下载任务"),
                                )
                            }
                        }
                    }
                    for ((session, tasks) in
                        batch
                            .filter { !cancelled(it) && prepared.add(it.record.resource) }
                            .groupBy { it.session }) {
                        if (Capability.IMPORT_EVENTS in session.capabilities) {
                            val report = reports.getOrPut(session) { ImportReport(session) }
                            report.total += tasks.size
                            if (report.total == tasks.size) report.send(ImportEvent.START)
                        }
                        try {
                            session.prepare(tasks.map { it.record.resource })
                        } catch (cancel: CancellationException) {
                            throw cancel
                        } catch (e: Exception) {
                            AppLog.w("Download", "无法批量准备，按单个文件重试")
                        }
                    }
                    val task =
                        synchronized(pendingLock) {
                            pending.firstOrNull()?.also { pending.remove(it) }
                        } ?: break
                    try {
                        val job = task.record
                        if (job.pending.isNotEmpty()) mediaStore.reclaim(job)
                        journal.store(job.copy(pending = "", tree = false, written = -1))
                        if (cancelled(task))
                            updateState(task.key, DownloadState(DownloadStatus.CANCELLED))
                        else downloadTask(task)
                        if (
                            _states.value[task.key]?.status in
                                setOf(DownloadStatus.SAVED, DownloadStatus.CANCELLED) ||
                                task.session.identityScope != IdentityScope.STABLE
                        )
                            journal.finish(job.resource)
                    } catch (cancel: CancellationException) {
                        throw cancel
                    } catch (failure: Exception) {
                        updateState(
                            task.key,
                            DownloadState(DownloadStatus.FAILED, error = failure.message),
                        )
                    }
                    reports[task.session]?.let { report ->
                        when (_states.value[task.key]?.status) {
                            DownloadStatus.SAVED -> {
                                report.saved++
                                report.send(ImportEvent.PROGRESS)
                            }
                            DownloadStatus.CANCELLED -> report.cancelled = true
                            else -> report.failed = true
                        }
                    }
                }
            } catch (cancel: CancellationException) {
                reports.values.forEach { it.cancelled = true }
                throw cancel
            } finally {
                reports.values.forEach { it.finish() }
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

        val rawTreeUri =
            if (fileType.isRaw) {
                runCatching { settingsStore.rawTreeUri.first() }.getOrNull()
            } else {
                null
            }
        val downloadedIds =
            runCatching {
                    when (fileType) {
                        DownloadFileType.JPG -> settingsStore.downloadedIds.first()
                        else -> settingsStore.downloadedRawIds.first()
                    }
                }
                .getOrDefault(emptySet())
        val existing = mediaStore.findByName(displayName, fileType, rawTreeUri)
        if (
            (!task.redownload || Build.VERSION.SDK_INT < 29) &&
                (existing != null || key.itemId in downloadedIds)
        ) {
            updateState(key, DownloadState(DownloadStatus.SAVED, uri = existing))
            return
        }

        var attempt = 0
        while (true) {
            if (cancelled(task)) {
                updateState(key, DownloadState(DownloadStatus.CANCELLED))
                return
            }
            try {
                val uri = downloadOnce(task, rawTreeUri)
                _published.update { it + 1 }
                updateState(key, DownloadState(DownloadStatus.SAVED, uri = uri))
                if (task.session.identityScope == IdentityScope.STABLE)
                    settingsStore.markDownloaded(key.itemId, fileType)
                AppLog.d("Download", "完成 ${task.label} -> $uri")
                return
            } catch (e: CancellationException) {
                throw e
            } catch (e: ImportCancelled) {
                updateState(key, DownloadState(DownloadStatus.CANCELLED))
                return
            } catch (e: Exception) {
                com.kitsch.gx85sync.core.logReadFailure(false, e)
                val kind = FailureKind.classify(e)
                attempt++
                AppLog.w("Download", "失败 ${task.label} attempt=$attempt: ${e.message}")
                if (!kind.retryable || attempt >= 3) {
                    updateState(
                        key,
                        DownloadState(DownloadStatus.FAILED, error = when (kind) {
                            FailureKind.MISSING -> "文件已移除或已变化，请刷新相册"
                            FailureKind.UNAUTHORIZED -> "读取被拒绝，请检查授权"
                            else -> e.message ?: "下载失败"
                        }),
                    )
                    return
                }
                delay(1000L * attempt)
            }
        }
    }

    private suspend fun downloadOnce(task: DownloadTask, rawTreeUri: String?): Uri =
        withContext(Dispatchers.IO) {
            val key = task.key
            val fileType = key.fileType
            val displayName = task.displayName
            var pendingFile: PendingFile? = null
            try {
                task.open().use { transfer ->
                    require(transfer.start == 0L)
                    val expected = verifiedSize(task.session.capabilities, task.expectedSize, transfer.total)
                    val totalBytes = expected ?: -1L
                    val headerDateTaken = transfer.capturedAt
                    pendingFile = mediaStore.createPending(displayName, fileType, rawTreeUri)
                    journal.store(
                        task.record.copy(
                            pending = pendingFile.uri.toString(),
                            tree = pendingFile.isDocumentTree,
                            written = -1,
                        )
                    )
                    val output =
                        mediaStore.openOutputStream(pendingFile) ?: throw IOException("无法打开输出流")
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
                                if (cancelled(task)) throw ImportCancelled()
                                val read = input.read(buffer)
                                if (read <= 0) break
                                if (headerRead < header.size) {
                                    val copy = minOf(header.size - headerRead, read)
                                    System.arraycopy(buffer, 0, header, headerRead, copy)
                                    headerRead += copy
                                }
                                out.write(buffer, 0, read)
                                bytes += read
                                if (
                                    bytes - lastNotify >= 256 * 1024 ||
                                        (totalBytes > 0 && bytes >= totalBytes)
                                ) {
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
                    AppLog.d("Download", "字节 目录=${task.expectedSize} 响应=${transfer.total} 实写=$bytes")
                    if (!matchesTransferSize(expected, transfer.total, bytes))
                        throw IOException("传输长度不符")
                    if (!isValidFileHeader(fileType, header, headerRead, bytes)) {
                        throw IOException("下载内容不是有效 ${fileType.label}（$bytes bytes）")
                    }
                    val dateTaken =
                        when (fileType) {
                            DownloadFileType.JPG ->
                                mediaStore.readExifDateTaken(pendingFile.uri) ?: headerDateTaken
                            else ->
                                headerDateTaken ?: mediaStore.readExifDateTaken(pendingFile.uri)
                        }
                    if (pendingFile.isDocumentTree)
                        journal.store(
                            task.record.copy(
                                pending = pendingFile.uri.toString(),
                                tree = true,
                                written = bytes,
                            )
                        )
                    return@withContext mediaStore.finalize(pendingFile, dateTaken)
                }
            } catch (e: Exception) {
                pendingFile?.let { mediaStore.delete(it) }
                throw e
            }
        }

    private class ImportCancelled : IOException()

    private fun cancelled(task: DownloadTask) =
        owners[task.key]?.let { it in cancellations } == true

    private fun updateState(key: DownloadKey, state: DownloadState) {
        synchronized(pendingLock) {
            val owner = owners[key] ?: return
            _states.update { it + (key to state) }
            _batches.update { all ->
                all.map { if (it.id != owner) it else it.copy(states = it.states + (key to state)) }
            }
        }
    }

    private fun pendingSize(): Int = synchronized(pendingLock) { pending.size }

    private fun startService() {
        val intent = Intent(appContext, DownloadService::class.java)
        runCatching { ContextCompat.startForegroundService(appContext, intent) }
            .onFailure { failure ->
                AppLog.w("Download", "启动下载服务失败: ${failure.message}")
                synchronized(pendingLock) {
                    if (!processing.get()) {
                        pending.forEach { queued ->
                            updateState(queued.key, DownloadState(DownloadStatus.FAILED, error = "导入服务未启动，请返回应用重试"))
                        }
                        pending.clear()
                    }
                }
            }
    }

    companion object {
        fun isValidFileHeader(
            fileType: DownloadFileType,
            header: ByteArray,
            headerRead: Int,
            totalBytes: Long,
        ): Boolean =
            fileType.valid(header, headerRead, totalBytes)
    }
}

internal fun verifiedSize(capabilities: Set<Capability>, listed: Long?, reported: Long?): Long? {
    // Some LUMIX directories report estimates. Keep the original check when HTTP lacks a size.
    if (Capability.ESTIMATED_SIZE !in capabilities && reported != null && listed != null && reported != listed)
        throw IOException("资源长度已变化，请刷新相册")
    return reported ?: listed
}
