package com.kitsch.gx85sync.platform

import camferry.Transfer
import java.io.File
import java.io.IOException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Only private, regenerable files live here. Open file descriptors survive LRU eviction. */
class PhotoDiskCache(
    private val root: File,
    private val maxBytes: Long = 512L shl 20,
    private val freeBytes: () -> Long = { root.usableSpace },
) {
    private val writer = Mutex()
    private val reserve = 512L shl 20
    // A new namespace makes old files unreachable even before the IO cleanup starts.
    private val directory = File(root, "run-" + java.util.UUID.randomUUID())

    fun purgePreviousRuns() {
        root.listFiles().orEmpty().forEach { file ->
            if (file != directory && file.name.startsWith("run-")) file.deleteRecursively()
            else if (file.extension == "photo" || file.extension == "part") file.delete()
        }
    }

    private fun entries() = directory.listFiles().orEmpty().filter { it.extension == "photo" }

    fun used() = entries().sumOf { it.length() }

    fun limit(): Long {
        directory.mkdirs()
        val free = freeBytes()
        return minOf(maxBytes, free / 10, (free - reserve).coerceAtLeast(0))
    }

    suspend fun clear() = writer.withLock {
        entries().forEach { if (!it.delete() && it.exists()) throw IOException("无法删除缓存") }
    }

    private fun roomFor(bytes: Long): Boolean {
        val capacity = limit()
        if (bytes > capacity || !directory.isDirectory) return false
        val files = entries().sortedBy { it.lastModified() }
        var used = files.sumOf { it.length() }
        for ((index, file) in files.withIndex()) {
            if (used + bytes <= capacity && files.size - index < 2048) break
            val length = file.length()
            if (file.delete()) used -= length
        }
        return used + bytes <= capacity
    }

    private fun hit(file: File, expected: Long?): Transfer? {
        val size = file.length()
        if (size <= 0 || expected != null && size != expected) return null
        val stream = try { file.inputStream() } catch (_: IOException) { return null }
        file.setLastModified(System.currentTimeMillis())
        return Transfer(stream, 0, size)
    }

    suspend fun open(
        id: String, expected: Long?, fill: Boolean, original: Boolean,
        remote: () -> Transfer,
    ): Transfer {
        require(id.length == 64 && id.all { it in "0123456789abcdef" })
        val target = File(directory, "$id.photo")
        hit(target, expected)?.let { return it }
        return writer.withLock {
            hit(target, expected)?.let { return@withLock it }
            val bound = expected ?: (16L shl 20)
            if (!fill || bound !in 1..(128L shl 20) || !roomFor(bound)) return@withLock remote()
            val part = File(directory, "$id.part")
            try {
                val out = try { part.outputStream() } catch (_: IOException) { return@withLock remote() }
                out.use { sink ->
                    remote().use { transfer ->
                        val buffer = ByteArray(64 * 1024)
                        var written = 0L
                        while (true) {
                            // Let an in-flight full preview finish for an import waiting on this key.
                            if (!original) currentCoroutineContext().ensureActive()
                            val n = transfer.stream.read(buffer)
                            if (n < 0) break
                            if (written + n > bound) throw IOException("图片超出标记长度")
                            sink.write(buffer, 0, n)
                            written += n
                        }
                        if (written == 0L || expected != null && written != expected ||
                            transfer.total != null && written != transfer.total)
                            throw IOException("图片传输不完整")
                    }
                }
                val signature = ByteArray(3)
                part.inputStream().use { java.io.DataInputStream(it).readFully(signature) }
                if (!com.kitsch.gx85sync.protocol.DownloadFileType.JPG.matches(signature))
                    throw IOException("预览数据无效")
                if (!part.renameTo(target)) throw IOException("缓存写入失败")
                hit(target, expected) ?: throw IOException("缓存已失效")
            } finally {
                part.delete()
            }
        }
    }
}
