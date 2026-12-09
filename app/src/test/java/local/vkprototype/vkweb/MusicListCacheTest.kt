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
}
