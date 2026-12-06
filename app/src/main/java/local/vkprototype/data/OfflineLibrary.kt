package local.vkprototype.data

import android.content.Context
import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import local.vkprototype.vkweb.MusicRow
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

internal data class OfflineTrack(val key: String, val title: String, val artist: String, val audio: File) {
    val cover: File? get() = File(audio.parentFile, "cover").takeIf(File::isFile)
}

internal class OfflineLibrary(context: Context) {
    private val folder = File(context.noBackupFilesDir, "music")

    suspend fun read(): List<OfflineTrack> = withContext(Dispatchers.IO) {
        folder.listFiles().orEmpty().filter { it.isDirectory && !it.name.startsWith('.') }
            .sortedByDescending(File::lastModified).mapNotNull { entry ->
                runCatching {
                    val audio = File(entry, "track.m4a")
                    val metadata = JSONObject(File(entry, "track.json").readText())
                    if (audio.length() > 0) OfflineTrack(metadata.getString("key"), metadata.getString("title"),
                        metadata.getString("artist"), audio) else null
                }.getOrNull()
            }
    }

    suspend fun save(row: MusicRow, download: suspend (audio: File, cover: File) -> Long): OfflineTrack {
        val name = UUID.randomUUID().toString()
        val pending = File(folder, ".$name")
        val completed = File(folder, name)
        try {
            withContext(Dispatchers.IO) {
                if (!pending.mkdirs()) throw IOException("Could not create track directory")
            }
            val audio = File(pending, "track.m4a")
            val cover = File(pending, "cover")
            val expectedDuration = download(audio, cover)
            return withContext(Dispatchers.IO) {
                val metadata = MediaMetadataRetriever()
                try {
                    metadata.setDataSource(audio.path)
                    val duration = metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                    if (metadata.extractMetadata(MediaMetadataRetriever.METADATA_KEY_HAS_AUDIO) != "yes" || duration == null ||
                        duration <= 0 || kotlin.math.abs(duration - expectedDuration) > 2_000
                    ) throw IOException("Downloaded audio is invalid")
                    if (!cover.isFile) metadata.embeddedPicture?.takeIf { it.size <= 2_000_000 }?.let(cover::writeBytes)
                } finally {
                    metadata.release()
                }
                File(pending, "track.json").writeText(JSONObject().put("key", row.key)
                    .put("title", row.title).put("artist", row.artist).toString())
                if (!pending.renameTo(completed)) throw IOException("Could not commit track")
                OfflineTrack(row.key, row.title, row.artist, File(completed, "track.m4a"))
            }
        } finally {
            withContext(NonCancellable + Dispatchers.IO) { pending.deleteRecursively() }
        }
    }

    suspend fun remove(track: OfflineTrack) = withContext(Dispatchers.IO) {
        val entry = track.audio.parentFile ?: throw IOException("Missing track directory")
        val deleted = File(folder, ".${entry.name}")
        if (!entry.renameTo(deleted)) throw IOException("Could not remove track")
        deleted.deleteRecursively()
    }
}
