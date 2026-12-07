package local.vkprototype.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsTest {
    @Test fun declinesTrackCount() {
        assertEquals(
            listOf("1 трек", "3 трека", "5 треков", "11 треков", "21 трек", "22 трека", "25 треков", "112 треков"),
            listOf(1, 3, 5, 11, 21, 22, 25, 112).map(::tracksCount),
        )
    }
}
