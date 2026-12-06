package local.vkprototype.data

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI

internal suspend fun loadTrackArtwork(url: String?, local: File?): Bitmap? = withContext(Dispatchers.IO) {
    if (local != null) {
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(local.path, options)
        if (options.outWidth !in 1..4096 || options.outHeight !in 1..4096) return@withContext null
        options.inJustDecodeBounds = false
        options.inSampleSize = (maxOf(options.outWidth, options.outHeight) / 512).coerceAtLeast(1)
        return@withContext BitmapFactory.decodeFile(local.path, options)
    }
    if (url == null) return@withContext null
    try {
        val uri = URI(url)
        val host = uri.host.orEmpty()
        if (uri.scheme != "https" || uri.userInfo != null || uri.port !in setOf(-1, 443) ||
            !host.endsWith(".vkuserphoto.ru") && !host.endsWith(".userapi.com")
        ) return@withContext null
        val connection = uri.toURL().openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.connectTimeout = 3_000
            connection.readTimeout = 3_000
            if (connection.responseCode != 200 || connection.contentType?.startsWith("image/") != true) {
                return@withContext null
            }
            val bytes = connection.inputStream.use { input ->
                val output = ByteArrayOutputStream()
                val chunk = ByteArray(8192)
                while (true) {
                    val n = input.read(chunk)
                    if (n < 0) break
                    if (output.size() + n > 1_000_000) return@withContext null
                    output.write(chunk, 0, n)
                }
                output.toByteArray()
            }
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            if (options.outWidth !in 1..4096 || options.outHeight !in 1..4096) return@withContext null
            options.inJustDecodeBounds = false
            options.inSampleSize = (maxOf(options.outWidth, options.outHeight) / 512).coerceAtLeast(1)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
        } finally {
            connection.disconnect()
        }
    } catch (_: IOException) {
        null
    } catch (_: java.net.URISyntaxException) {
        null
    }
}
