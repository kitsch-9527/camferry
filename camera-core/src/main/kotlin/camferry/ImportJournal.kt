package camferry

import java.io.*
import java.nio.file.Files
import java.nio.file.StandardCopyOption.*

data class ImportRecord(
    val resource: ResourceKey, val format: String, val name: String, val label: String,
    val size: Long?, val itemId: String, val camera: Boolean,
    val pending: String = "", val tree: Boolean = false, val written: Long = -1
)

/** One atomic record per original. No credentials, session tokens or network URLs. */
class ImportJournal(private val dir: File) {
    private val magic = 0x43464a42 // CFJB
    private fun file(key: ResourceKey) = File(dir, key.digest() + ".job")

    @Synchronized fun store(job: ImportRecord) {
        check(dir.isDirectory || dir.mkdirs())
        val target = file(job.resource)
        val tmp = File(dir, target.name + ".tmp")
        FileOutputStream(tmp).use { stream ->
            val out = DataOutputStream(stream)
            out.writeInt(magic)
            out.writeInt(2)
            with(job.resource) {
                listOf(source.adapter, source.device, source.storage, folder, objectId, generation,
                    variant, job.format, job.name, job.label, job.itemId, job.pending).forEach(out::writeUTF)
            }
            out.writeLong(job.size ?: -1)
            out.writeBoolean(job.camera)
            out.writeBoolean(job.tree)
            out.writeLong(job.written)
            out.writeUTF(job.resource.digest())
            stream.fd.sync()
        }
        Files.move(tmp.toPath(), target.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
    }

    @Synchronized fun finish(key: ResourceKey) {
        Files.deleteIfExists(file(key).toPath())
    }

    fun records(source: Source): List<ImportRecord> = matching { it == source }

    // Only discard explicitly session-scoped jobs from a previous connection to this adapter.
    fun expiredSessions(current: Source): List<ImportRecord> = matching {
        it.adapter == current.adapter && it != current && it.storage.matches(Regex("session:[0-9a-f]{64}"))
    }

    @Synchronized private fun matching(accept: (Source) -> Boolean): List<ImportRecord> =
        dir.listFiles().orEmpty().filter { it.extension == "job" }.sortedBy { it.lastModified() }.mapNotNull { f ->
            try {
                DataInputStream(f.inputStream().buffered()).use { input ->
                    require(input.readInt() == magic)
                    val version = input.readInt()
                    require(version in 1..2)
                    val s = Source(input.readUTF(), input.readUTF(), input.readUTF())
                    if (!accept(s)) return@use null
                    val key = ResourceKey(s, input.readUTF(), input.readUTF(), input.readUTF(), input.readUTF())
                    require(file(key) == f)
                    val format = input.readUTF()
                    val name = input.readUTF()
                    val label = input.readUTF()
                    val id = input.readUTF()
                    val pending = input.readUTF()
                    val record = ImportRecord(key, format, name, label, input.readLong().takeIf { it >= 0 },
                        id, input.readBoolean(), pending, input.readBoolean(), input.readLong())
                    if (version == 2) require(input.readUTF() == key.digest())
                    record
                }
            } catch (_: IOException) { null }
              catch (_: IllegalArgumentException) { null }
        }
}

/** False for partial output or for lengths which contradict an earlier successful camera response. */
fun matchesTransferSize(expected: Long?, reported: Long?, actual: Long): Boolean =
    actual >= 0 && (expected == null || actual == expected) && (reported == null || actual == reported)
