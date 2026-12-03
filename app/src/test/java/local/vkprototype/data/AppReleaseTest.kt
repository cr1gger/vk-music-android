package local.vkprototype.data

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class AppReleaseTest {
    private val hash = "a".repeat(64)

    @Test fun parsesValidManifest() {
        assertEquals(AvailableRelease("1.2.3", 42), parseReleaseManifest(
            """{"version":"1.2.3","versionCode":42,"sha256":"$hash"}"""
        ))
    }

    @Test fun rejectsMalformedVersion() {
        listOf("1.2", "1.2.3-beta", "v1.2.3").forEach { version ->
            assertThrows(JSONException::class.java) {
                parseReleaseManifest("""{"version":"$version","versionCode":1,"sha256":"$hash"}""")
            }
        }
    }

    @Test fun rejectsNonPositiveVersionCode() {
        listOf(0, -1).forEach { code ->
            assertThrows(JSONException::class.java) {
                parseReleaseManifest("""{"version":"1.2.3","versionCode":$code,"sha256":"$hash"}""")
            }
        }
    }

    @Test fun rejectsMalformedSha256() {
        listOf("a".repeat(63), "A".repeat(64), "g".repeat(64)).forEach { sha ->
            assertThrows(JSONException::class.java) {
                parseReleaseManifest("""{"version":"1.2.3","versionCode":1,"sha256":"$sha"}""")
            }
        }
    }
}
