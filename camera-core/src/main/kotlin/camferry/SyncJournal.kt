package camferry

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/**
 * One file per device, medium and query. Successful imports remain in the
 * ledger so a repeated boundary record cannot schedule the same resource.
 */
class SyncJournal(private val directory: File) : SyncStore {
    private data class Snapshot(
        val token: String?,
        val pending: MutableMap<String, Asset> = linkedMapOf(),
        val completed: MutableSet<String> = mutableSetOf(),
    )

    override fun checkpoint(scope: Scope): String? = transaction(scope) { it.token }

    fun pending(scope: Scope): List<Asset> = transaction(scope) { it.pending.values.toList() }

    override fun commit(scope: Scope, previous: String?, batch: Changes): Boolean = transaction(scope) { state ->
        if (state.token != previous) return@transaction false
        for (asset in batch.assets) {
            require(asset.key.source == scope.source && asset.role == Role.ORIGINAL)
            val id = asset.key.digest()
            if (id !in state.completed) state.pending.putIfAbsent(id, asset)
        }
        save(scope, state.copy(token = batch.nextCheckpoint))
        true
    }

    fun published(scope: Scope, key: ResourceKey) = transaction(scope) { state ->
        val id = key.digest()
        if (state.pending.remove(id) != null) {
            state.completed.add(id)
            save(scope, state)
        }
    }

    private fun file(scope: Scope): File {
        val id = ResourceKey(scope.source, scope.query, "sync", scope.tokenVersion.toString(), "journal")
        return File(directory, id.digest())
    }

    private fun <T> transaction(scope: Scope, block: (Snapshot) -> T): T = synchronized(lock) {
        val file = file(scope)
        val state = if (!file.exists()) Snapshot(null) else {
            DataInputStream(file.inputStream().buffered()).use { input ->
                check(input.readInt() == 1) { "Unsupported journal version" }
                val snapshot = Snapshot(input.readUTF())
                repeat(input.readInt()) {
                    val key = ResourceKey(scope.source, input.readUTF(), input.readUTF(), input.readUTF(), input.readUTF())
                    snapshot.pending[key.digest()] = Asset(key, Role.ORIGINAL, input.readUTF(),
                        input.readUTF().ifEmpty { null }, input.readLong().takeIf { it >= 0 })
                }
                repeat(input.readInt()) { snapshot.completed.add(input.readUTF()) }
                snapshot
            }
        }
        block(state)
    }

    private fun save(scope: Scope, state: Snapshot) {
        directory.mkdirs()
        val temp = File.createTempFile("sync", ".tmp", directory)
        try {
            temp.outputStream().use { stream ->
                val out = DataOutputStream(stream.buffered())
                out.writeInt(1)
                out.writeUTF(requireNotNull(state.token))
                out.writeInt(state.pending.size)
                for (asset in state.pending.values) {
                    val key = asset.key
                    listOf(key.folder, key.objectId, key.generation, key.variant, asset.deliveredFormat,
                        asset.sourceFormat.orEmpty()).forEach(out::writeUTF)
                    out.writeLong(asset.size ?: -1)
                }
                out.writeInt(state.completed.size)
                state.completed.forEach(out::writeUTF)
                out.flush()
                stream.fd.sync()
            }
            Files.move(temp.toPath(), file(scope).toPath(),
                StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            temp.delete()
        }
    }

    private companion object { val lock = Any() }
}
