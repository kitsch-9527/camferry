package camferry

/** One browsing history per session. A failed read never advances the cursor. */
class MediaRepository(private val session: Session, private val limit: Int = 30) {
    private val consumed = mutableSetOf<Cursor>()
    var folder = ""
        private set
    var page = Page(emptyList(), emptyList(), null)
        private set

    suspend fun load(path: String = folder, more: Boolean = false): Page {
        require(!more || path == folder)
        val cursor = if (more) page.next ?: return page else null
        val incoming = session.list(path, cursor, limit)
        incoming.next?.let {
            require(it.folder == path && it.session == session.sessionId && it.token.isNotBlank())
            require(!more || (it != cursor && it !in consumed)) { "设备返回了重复的分页标记" }
        }
        val rows = if (more) page.media + incoming.media else incoming.media
        val folders = if (more) page.folders + incoming.folders else incoming.folders
        val seen = hashSetOf<ResourceKey>()
        val merged = incoming.copy(
            folders = folders.distinctBy { it.id },
            media = rows.filter { row ->
                val key = row.assets.firstOrNull()?.key ?: return@filter true
                seen.add(key.copy(variant = "media"))
            },
            total = incoming.total ?: page.total.takeIf { more },
        )
        if (cursor == null) consumed.clear() else consumed.add(cursor)
        folder = path
        page = merged
        return page
    }
}

fun Media.previews() = assets.filter { it.role == Role.PREVIEW }
    .sortedWith(compareBy<Asset> { it.previewRank }.thenBy { it.size ?: 0L })
