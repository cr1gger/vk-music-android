package local.vkprototype.vkweb

import androidx.compose.runtime.mutableStateMapOf

internal data class MusicListKey(val source: MusicSource, val query: String = "") {
    companion object {
        fun of(source: MusicSource, query: String = "") =
            MusicListKey(source, if (source == MusicSource.SEARCH) query.trim().take(160) else "")
    }
}

internal val MusicSnapshot.listKey: MusicListKey?
    get() = source?.let { MusicListKey.of(it, query) }

internal class MusicListCache {
    private data class Entry(val snapshot: MusicSnapshot, val expiresAt: Long)

    private val entries = mutableStateMapOf<MusicListKey, Entry>()
    private val retryAt = mutableMapOf<MusicListKey, Long>()

    fun snapshot(key: MusicListKey): MusicSnapshot? = entries[key]?.snapshot

    fun canRequest(key: MusicListKey, now: Long): Boolean =
        now >= (entries[key]?.expiresAt ?: 0) && now >= (retryAt[key] ?: 0)

    fun clearSearchResults() {
        entries.keys.filter { it.source == MusicSource.SEARCH }.forEach(entries::remove)
    }

    fun put(key: MusicListKey, snapshot: MusicSnapshot, now: Long, refreshed: Boolean) {
        val existing = entries[key]
        val expiry = when {
            key.source == MusicSource.SEARCH -> 0L
            refreshed || existing == null -> now + 60_000
            else -> existing.expiresAt
        }
        val entry = Entry(snapshot.copy(player = null), expiry)
        if (existing == entry) return
        if (refreshed) {
            entries.entries.filter { it.key != key && it.value.expiresAt <= now }.map { it.key }.forEach(entries::remove)
            retryAt.remove(key)
        }
        entries[key] = entry
    }

    fun failed(key: MusicListKey, now: Long) {
        if (key.source == MusicSource.SEARCH) return
        retryAt.entries.removeAll { it.value <= now }
        retryAt[key] = now + 5_000
    }

    fun changed(key: MusicListKey, row: MusicRow) {
        val added = key.source != MusicSource.COLLECTION
        if (added) entries.remove(MusicListKey.of(MusicSource.COLLECTION))
        for ((entryKey, entry) in entries.toMap()) {
            val rows = if (entryKey.source == MusicSource.COLLECTION) {
                entry.snapshot.rows.filterNot { it.key == row.key }
            } else {
                val matchKeyOnly = !row.key.startsWith("result-")
                entry.snapshot.rows.map {
                    if (it.key == row.key && (matchKeyOnly || entryKey == key && it.title == row.title && it.artist == row.artist)) {
                        it.copy(saved = added)
                    } else it
                }
            }
            if (rows != entry.snapshot.rows) entries[entryKey] = entry.copy(snapshot = entry.snapshot.copy(rows = rows))
        }
    }

    fun clear() {
        entries.clear()
        retryAt.clear()
    }
}
