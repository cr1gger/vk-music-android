package local.vkprototype.vkweb

import org.junit.Assert.*
import org.junit.Test

class MusicListCacheTest {
    private val cache = MusicListCache()
    private val key = MusicListKey.of(MusicSource.CHART)
    private val row = MusicRow("track-1", 0, "Track", "Artist", "3:00")
    private fun snapshot() = MusicSnapshot(MusicSource.CHART, "", listOf(row), null)

    @Test fun refreshedSnapshotExpiresAfterSixtySecondsAndCanBeRefreshed() {
        cache.put(key, snapshot(), now = 1_000, refreshed = true)
        assertFalse(cache.canRequest(key, 60_999))
        assertTrue(cache.canRequest(key, 61_000))
        cache.put(key, snapshot(), now = 61_000, refreshed = true)
        assertFalse(cache.canRequest(key, 120_999))
        assertTrue(cache.canRequest(key, 121_000))
    }

    @Test fun failedRequestCanRetryAfterFiveSeconds() {
        cache.failed(key, now = 10_000)
        assertFalse(cache.canRequest(key, 14_999))
        assertTrue(cache.canRequest(key, 15_000))
    }

    @Test fun unrefreshedUpdateKeepsExistingExpiryAndClearsPlayerFromCache() {
        val player = OnlinePlayer("Playing", "Artist", null, null, "", "", false, true,
            false, null, null, null)
        cache.put(key, snapshot().copy(player = player), now = 1_000, refreshed = true)
        cache.put(key, snapshot(), now = 20_000, refreshed = false)
        assertTrue(cache.canRequest(key, 61_000))
        assertFalse(cache.canRequest(key, 60_999))
        assertNull(cache.snapshot(key)?.player)
    }

    @Test fun searchCanBeRequestedImmediatelyAgainAndClearingSearchKeepsChart() {
        val searchKey = MusicListKey.of(MusicSource.SEARCH, "  jazz  ")
        val searchSnapshot = snapshot().copy(source = MusicSource.SEARCH, query = "jazz")
        cache.put(key, snapshot(), now = 1_000, refreshed = true)
        cache.put(searchKey, searchSnapshot, now = 1_000, refreshed = true)
        cache.failed(searchKey, now = 1_000)

        assertTrue(cache.canRequest(searchKey, 1_001))
        assertEquals(searchSnapshot, cache.snapshot(searchKey))

        cache.clearSearchResults()

        assertNull(cache.snapshot(searchKey))
        assertEquals(snapshot(), cache.snapshot(key))
        assertFalse(cache.canRequest(key, 1_001))
    }

    @Test fun membershipChangesPropagateAcrossRecordingAliasesAndRefreshCollection() {
        val collectionKey = MusicListKey.of(MusicSource.COLLECTION)
        val chartRow = row.copy(trackId = 42L, saved = true)
        val alias = row.copy(key = "result-0", trackId = 42L, saved = true)
        cache.put(key, snapshot().copy(rows = listOf(chartRow)), now = 1_000, refreshed = true)
        cache.put(collectionKey, MusicSnapshot(MusicSource.COLLECTION, "", listOf(chartRow), null),
            now = 1_000, refreshed = true)
        val searchKey = MusicListKey.of(MusicSource.SEARCH, "track")
        cache.put(searchKey, MusicSnapshot(MusicSource.SEARCH, "track", listOf(alias), null),
            now = 1_000, refreshed = true)

        cache.changed(collectionKey, chartRow)

        assertEquals(false, cache.snapshot(key)?.rows?.single()?.saved)
        assertEquals(false, cache.snapshot(searchKey)?.rows?.single()?.saved)
        assertTrue(cache.canRequest(collectionKey, 1_001))
        assertEquals(false, cache.membership(alias))

        cache.changed(key, chartRow)

        assertEquals(true, cache.snapshot(key)?.rows?.single()?.saved)
        assertEquals(true, cache.snapshot(searchKey)?.rows?.single()?.saved)
        assertEquals(true, cache.membership(alias))

        val otherSearchKey = MusicListKey.of(MusicSource.SEARCH, "other")
        cache.put(otherSearchKey, MusicSnapshot(MusicSource.SEARCH, "other", emptyList(), null),
            now = 62_000, refreshed = true)
        assertNull(cache.snapshot(key))
        assertNull(cache.snapshot(searchKey))
        cache.changed(collectionKey, chartRow)

        assertEquals(false, cache.membership(alias))
    }

    @Test fun collectionRefreshKeepsVisibleSearchAndLeavesItImmediatelyRequestable() {
        val searchKey = MusicListKey.of(MusicSource.SEARCH, "jazz")
        val search = MusicSnapshot(MusicSource.SEARCH, "jazz", listOf(row), null)
        val collectionKey = MusicListKey.of(MusicSource.COLLECTION)
        cache.put(searchKey, search, now = 1_000, refreshed = true)
        cache.put(collectionKey, MusicSnapshot(MusicSource.COLLECTION, "", emptyList(), null),
            now = 62_000, refreshed = true, keep = searchKey)

        assertEquals(search, cache.snapshot(searchKey))
        assertTrue(cache.canRequest(searchKey, 62_001))
    }
}
