package local.vkprototype.data

import org.json.JSONException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.security.MessageDigest
import kotlinx.coroutines.runBlocking

class AppReleaseTest {
    private val hash = "a".repeat(64)

    @Test fun parsesValidManifest() {
        assertEquals(AvailableRelease("1.2.3", 42, hash), parseReleaseManifest(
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

    @Test fun copiesVerifiedApkAndReportsProgress() = runBlocking {
        val content = ByteArray(20_000) { (it % 251).toByte() }
        val sha = MessageDigest.getInstance("SHA-256").digest(content)
            .joinToString("") { "%02x".format(it) }
        val output = ByteArrayOutputStream()
        val progress = mutableListOf<Int>()

        copyVerifiedApk(ByteArrayInputStream(content), output, sha, content.size.toLong(), progress::add)

        assertArrayEquals(content, output.toByteArray())
        assertTrue(progress.isNotEmpty())
        assertEquals(100, progress.last())
        assertTrue(progress.zipWithNext().all { (before, after) -> after >= before })
    }

    @Test fun rejectsWrongHashAndTruncatedInput() {
        val content = "apk-content".toByteArray()
        val goodHash = MessageDigest.getInstance("SHA-256").digest(content)
            .joinToString("") { "%02x".format(it) }
        assertThrows(IOException::class.java) {
            runBlocking { copyVerifiedApk(ByteArrayInputStream(content), ByteArrayOutputStream(), hash, content.size.toLong(), {}) }
        }
        // A short body with the release's full-body digest is rejected as a checksum mismatch.
        assertThrows(IOException::class.java) {
            runBlocking { copyVerifiedApk(ByteArrayInputStream(content.copyOf(content.size - 1)), ByteArrayOutputStream(), goodHash, content.size.toLong(), {}) }
        }
    }
}
