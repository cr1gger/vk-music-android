package local.vkprototype.data

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject

internal data class AvailableRelease(val name: String, val code: Int)

internal fun parseReleaseManifest(body: String): AvailableRelease {
    val json = JSONObject(body)
    val version = json.getString("version")
    val code = json.getInt("versionCode")
    val sha = json.getString("sha256")
    if (!version.matches(Regex("[0-9]+\\.[0-9]+\\.[0-9]+")) || code <= 0 ||
        !sha.matches(Regex("[0-9a-f]{64}"))
    ) throw JSONException("Invalid release manifest")
    return AvailableRelease(version, code)
}

internal suspend fun readLatestRelease(repository: String): AvailableRelease = withContext(Dispatchers.IO) {
    val url = URI("https://github.com/$repository/releases/latest/download/update.json").toURL()
    val connection = url.openConnection() as HttpURLConnection
    try {
        connection.connectTimeout = 5_000
        connection.readTimeout = 5_000
        if (connection.responseCode != 200) throw IOException("Release manifest is unavailable")
        val body = connection.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
            val output = StringBuilder()
            val buffer = CharArray(512)
            while (true) {
                val count = reader.read(buffer)
                if (count < 0) break
                if (output.length + count > 4_096) throw IOException("Release manifest is too large")
                output.append(buffer, 0, count)
            }
            output.toString()
        }
        parseReleaseManifest(body)
    } finally {
        connection.disconnect()
    }
}
