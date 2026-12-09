package local.vkprototype.vkweb

import android.webkit.WebView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import kotlin.coroutines.coroutineContext
import kotlin.coroutines.resume

internal fun offlineSourceScript(row: MusicRow) = """
    (() => {
        const key = ${JSONObject.quote(row.key)};
        const params = new URLSearchParams(location.search);
        const route = location.pathname;
        const audioRoute = /^\/audio(?:s-?\d+)?\/?${'$'}/.test(route);
        const collectionData = route === '/.well-known/vkprototype-collection';
        if (!['https://m.vk.ru', 'https://m.vk.com'].includes(location.origin) || params.has('q') ||
            (!collectionData && !audioRoute && route !== '$CHART_PATH')) return false;
        const elements = collectionData ? [] :
            document.querySelectorAll('.AudioPlaylistRoot > .audio_item[data-id]');
        const item = Array.from(elements).find(el => el.dataset.id === key);
        const raw = item?.dataset.audio ?? window.vkAndroidOfflineRows?.get(key);
        $MODERN_TRACK_COMPONENTS
        const modernAudio = () => {
            if (route === '$CHART_PATH') {
                const playlist = document.querySelector('[data-testid=MusicPlaylistPage]');
                if (playlist?.dataset.id !== '$CHART_PATH'.split('/').at(-1)) return null;
            } else if (!audioRoute || params.get('section') !== 'my_audios') {
                return null;
            }
            for (const button of document.querySelectorAll('$MODERN_TRACK_BUTTON')) {
                for (const component of modernTrackComponents(button.parentElement)) {
                    const model = component.memoizedProps?.track;
                    if (model?.key !== key) continue;
                    const audio = model.entity?.apiAudio;
                    if (audio && String(audio.owner_id) + '_' + String(audio.id) === key) return audio;
                }
            }
            return null;
        };
        const modern = raw ? null : modernAudio();
        if (!raw && !modern) return false;
        const handle = {state: 'pending'};
        window.vkAndroidOfflineSource = handle;
        const allowed = u => u.protocol === 'https:' && !u.username && !u.password && !u.port &&
            /(?:^|\.)(vkuser\.net|okcdn\.ru)${'$'}/i.test(u.hostname);
        (async () => {
            const track = raw ? JSON.parse(raw) : null;
            if (track && key !== String(track[1]) + '_' + String(track[0])) throw new Error();
            const expectedDuration = Number(track ? track[5] : modern.duration);
            const streams = track ? JSON.parse(track[12]).audio_streams : modern.audio_streams;
            const url = new URL(streams.find(stream => stream.type === 'dash').url);
            if (!allowed(url)) throw new Error();
            const response = await fetch(url, {redirect: 'error', signal: AbortSignal.timeout(6000)});
            if (!response.ok || !response.headers.get('content-type')?.includes('application/dash+xml')) throw new Error();
            const xml = new DOMParser().parseFromString(await response.text(), 'application/xml');
            const root = xml.documentElement;
            if (root.localName !== 'MPD' || root.getAttribute('type') !== 'static' ||
                xml.getElementsByTagNameNS('*', 'Period').length !== 1 ||
                xml.getElementsByTagNameNS('*', 'ContentProtection').length) throw new Error();
            const duration = Number(/^PT(\d+(?:\.\d+)?)S${'$'}/.exec(root.getAttribute('mediaPresentationDuration') || '')?.[1]);
            if (!(duration > 0) || !(expectedDuration > 0) || Math.abs(duration - expectedDuration) > 2) throw new Error();
            const reps = Array.from(xml.getElementsByTagNameNS('*', 'Representation'))
                .filter(rep => rep.getAttribute('mimeType') === 'audio/mp4' &&
                    rep.getAttribute('codecs') === 'mp4a.40.2' && rep.getElementsByTagNameNS('*', 'SegmentBase').length)
                .sort((a, b) => Number(a.getAttribute('bandwidth')) - Number(b.getAttribute('bandwidth')));
            const base = reps[0]?.getElementsByTagNameNS('*', 'BaseURL')[0]?.textContent?.trim();
            const audio = base ? new URL(base, response.url) : null;
            if (!audio || !allowed(audio) || audio.searchParams.has('bytes')) throw new Error();
            const cover = typeof track?.[14] === 'string' ? track[14].split(',').find(value => value.startsWith('https:')) :
                ${JSONObject.quote(row.cover.orEmpty())};
            Object.assign(handle, {state: 'ready', audio: audio.href, cover: cover || '', duration: Math.round(duration * 1000)});
        })().catch(() => { handle.state = 'failed'; });
        return true;
    })()
""".trimIndent()

internal suspend fun WebView.evaluateOffline(script: String): String? = suspendCancellableCoroutine { result ->
    evaluateJavascript(script) { if (result.isActive) result.resume(it) }
}

internal suspend fun downloadVkOfflineFiles(result: JSONObject, audio: File, cover: File, userAgent: String): Long {
    val source = offlineUrl(result.getString("audio"), audioHosts) ?: throw IOException("Invalid audio host")
    downloadFile(source, audio, "audio/mp4", 100_000_000, userAgent)
    val picture = offlineUrl(result.optString("cover"), setOf("vkuserphoto.ru", "userapi.com"))
    if (picture != null) {
        try {
            downloadFile(picture, cover, "image/", 2_000_000, userAgent)
        } catch (_: IOException) {
            cover.delete()
        }
    }
    return result.getLong("duration")
}

private val audioHosts = setOf("vkuser.net", "okcdn.ru")

private fun offlineUrl(text: String, hosts: Set<String>): URI? {
    val uri = runCatching { URI(text) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    return uri.takeIf {
        it.scheme == "https" && it.userInfo == null && it.fragment == null && it.port in listOf(-1, 443) &&
            hosts.any { domain -> host == domain || host.endsWith(".$domain") }
    }
}

private suspend fun downloadFile(uri: URI, target: File, contentType: String, limit: Long, userAgent: String) = withContext(Dispatchers.IO) {
    val connection = uri.toURL().openConnection() as HttpURLConnection
    try {
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 8_000
        connection.readTimeout = 8_000
        connection.setRequestProperty("Accept-Encoding", "identity")
        connection.setRequestProperty("User-Agent", userAgent)
        val type = connection.contentType?.substringBefore(';').orEmpty()
        val matches = if (contentType.endsWith('/')) type.startsWith(contentType) else type == contentType
        val length = connection.contentLengthLong
        if (connection.responseCode != 200 || !matches || length !in 1..limit ||
            connection.getHeaderField("Content-Range") != null
        ) throw IOException("Unexpected response for offline file")
        connection.inputStream.use { input ->
            target.outputStream().use { output ->
                val buffer = ByteArray(32_768)
                var copied = 0L
                while (true) {
                    coroutineContext.ensureActive()
                    val count = input.read(buffer)
                    if (count < 0) break
                    copied += count
                    if (copied > length) throw IOException("Offline file exceeds the declared size")
                    output.write(buffer, 0, count)
                }
                if (copied != length) throw IOException("Offline file is incomplete")
            }
        }
    } finally {
        connection.disconnect()
    }
}
