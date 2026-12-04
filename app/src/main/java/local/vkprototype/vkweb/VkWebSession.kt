package local.vkprototype.vkweb

import android.annotation.SuppressLint
import android.content.Context
import android.net.Uri
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.FrameLayout
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import local.vkprototype.R
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

internal data class VkPlayerControls(
    val canPlay: Boolean,
    val canPause: Boolean,
    val canGoPrevious: Boolean,
    val canGoNext: Boolean,
)

@SuppressLint("SetJavaScriptEnabled")
internal class VkWebSession(
    context: Context,
    private val onRendererGone: () -> Unit,
) : FrameLayout(context) {
    var status by mutableStateOf<String?>(null)
        private set
    var canGoBack by mutableStateOf(false)
        private set
    var music by mutableStateOf<MusicSnapshot?>(null)
        private set
    var musicRoute by mutableStateOf(false)
        private set
    val bridgeAvailable = WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)
    private val canMute = WebViewFeature.isFeatureSupported(WebViewFeature.MUTE_AUDIO)
    private var collectionRequested = false
    private var signOutRequested = false
    private var playbackRequested = false
    private var documentGeneration = 0
    private var browser by mutableStateOf<WebView?>(try {
        WebView(context)
    } catch (_: RuntimeException) {
        status = context.getString(R.string.webview_unavailable)
        null
    })
    val available: Boolean get() = browser != null

    init {
        browser?.let { view ->
            setPlaybackRequested(view, false)
            if (bridgeAvailable) {
                WebViewCompat.addWebMessageListener(view, "vkAndroidMusic", mobileOrigins) { sender, message, origin, main, _ ->
                    if (!main || origin.toString() !in mobileOrigins || browser !== sender ||
                        sender.url?.let { isMobileMusic(Uri.parse(it)) } != true
                    ) return@addWebMessageListener
                    val body = message.data ?: return@addWebMessageListener
                    if (body.length > 800_000) return@addWebMessageListener
                    try {
                        val payload = JSONObject(body)
                        if (payload.optInt("version") == 1 && payload.optInt("generation", -1) == documentGeneration) {
                            music = parseMusicSnapshot(payload)
                            if (!playbackRequested && music?.player?.playing == true) {
                                sendPlayerCommand(VkPlayerCommand.PAUSE) {}
                            }
                        }
                    } catch (_: JSONException) {
                        // Ignore a malformed snapshot and keep the last valid data for this document.
                    }
                }
            }
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                // Chromium selects its media policy when the document is created.
                mediaPlaybackRequiresUserGesture = !canMute
            }
            view.webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                    if (!request.isForMainFrame || isVkOrigin(request.url)) return false
                    status = context.getString(R.string.navigation_blocked)
                    return true
                }

                override fun onPageStarted(view: WebView, url: String, favicon: android.graphics.Bitmap?) {
                    documentGeneration++
                    setPlaybackRequested(view, false)
                    music = null
                    status = null
                }

                override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                    canGoBack = view.canGoBack()
                    musicRoute = isMobileMusic(Uri.parse(url))
                }

                override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                    if (request.isForMainFrame) status = context.getString(R.string.load_failed)
                }

                override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, response: WebResourceResponse) {
                    if (request.isForMainFrame) {
                        status = context.getString(R.string.http_failed, response.statusCode)
                    }
                }

                override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                    close()
                    onRendererGone()
                    status = context.getString(R.string.renderer_failed)
                    return true
                }
            }
            addView(view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    fun openHome(): Boolean = open("https://vk.ru/")
    fun openMusic(): Boolean = open("https://vk.ru/audio")
    fun openChart(): Boolean = open("https://vk.ru/music/playlist/-147845620_2735_c3c868612654f6a991")

    fun openSignOut(): Boolean {
        signOutRequested = openHome()
        return signOutRequested
    }

    fun openCollection() {
        if (music?.source == MusicSource.COLLECTION) return
        collectionRequested = true
        if (!musicRoute || music?.source == MusicSource.CHART) {
            open("https://vk.ru/audio", keepCollectionRequest = true)
        }
    }

    fun search(query: String) {
        val url = Uri.parse("https://m.vk.ru/audio").buildUpon()
            .appendQueryParameter("section", "general").appendQueryParameter("q", query.take(160)).build()
        open(url.toString())
    }

    fun refreshMusic() {
        val view = browser ?: return
        if (signOutRequested) showSignOutConfirmation(view)
        if (!bridgeAvailable) return
        if (collectionRequested && music?.source == MusicSource.COLLECTION) collectionRequested = false
        if (collectionRequested) {
            evaluateMusic("""
                if (params.get('section') === 'my' && !query) return true;
                const link = select('a.SliderTabs__tab').find(el => clean(el) === 'Моя музыка');
                return click(link);
            """) {}
        }
        if (!musicRoute) return
        view.evaluateJavascript(musicSnapshotScript(documentGeneration), null)
    }

    private fun showSignOutConfirmation(view: WebView) {
        val generation = documentGeneration
        val url = view.url ?: return
        val uri = Uri.parse(url)
        if (!isVkOrigin(uri) || uri.host !in setOf("m.vk.ru", "m.vk.com")) return
        view.evaluateJavascript("""
            (() => {
                if (!['https://m.vk.ru', 'https://m.vk.com'].includes(location.origin)) return false;
                const link = (path, label) => [...document.querySelectorAll('a')].find(el =>
                    el.origin === location.origin && el.pathname === path &&
                    el.textContent.trim() === label && el.getClientRects().length > 0);
                if (['/', '/feed'].includes(location.pathname)) {
                    link('/menu', 'Ещё')?.click();
                    return false;
                }
                if (location.pathname === '/menu') {
                    link('/settings', 'Настройки')?.click();
                    return false;
                }
                if (location.pathname !== '/settings') return false;
                const button = [...document.querySelectorAll('[role=button].vkuiSimpleCell__host')]
                    .find(el => el.textContent.trim() === 'Выйти' && el.getClientRects().length > 0);
                if (!button) return false;
                button.click();
                return true;
            })()
        """.trimIndent()) { shown ->
            if (shown == "true" && documentGeneration == generation && view.url == url) signOutRequested = false
        }
    }

    fun showWebContent(show: Boolean) {
        importantForAccessibility = if (show) View.IMPORTANT_FOR_ACCESSIBILITY_AUTO
        else View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
    }

    fun playRow(expected: MusicSource, query: String, row: MusicRow, allowCollapse: Boolean = true,
                onResult: (Boolean) -> Unit) {
        val view = browser ?: return onResult(false)
        evaluateMusic("""
            if (source !== "${expected.name}" || query !== ${JSONObject.quote(query)}) return false;
            const el = nodes[${row.index}];
            if (!el || identify(el, ${row.index}) !== ${JSONObject.quote(row.key)} ||
                titleOf(el) !== ${JSONObject.quote(row.title)} || artistOf(el) !== ${JSONObject.quote(row.artist)}) return false;
            const handle = expanded('handle');
            if ($allowCollapse && handle && click(handle)) return 'collapsed';
            const button = source === 'SEARCH' ? el.querySelector('.vkuiImage__host') : el.querySelector('button.ai_play');
            if (!button || button.disabled) return false;
            button.scrollIntoView({block:'center', behavior:'instant'});
            const r = button.getBoundingClientRect();
            const x = r.x + r.width / 2, y = r.y + r.height / 2;
            const vp = window.visualViewport;
            const hit = document.elementFromPoint(x,y);
            return vp && (source === 'SEARCH' ? el.contains(hit) : button.contains(hit)) ?
                [(x-vp.offsetLeft)/vp.width, (y-vp.offsetTop)/vp.height] : false;
        """) { result ->
            if (result == "\"collapsed\"") {
                val generation = documentGeneration
                view.postDelayed({
                    if (generation == documentGeneration && browser === view) {
                        playRow(expected, query, row, allowCollapse = false, onResult = onResult)
                    } else onResult(false)
                }, 400)
            } else {
                onResult(tapPlayerControl(view, result, startsPlayback = true))
            }
        }
    }

    fun loadMore(source: MusicSource) {
        evaluateMusic("""
            if (source !== "${source.name}") return false;
            const last = nodes.at(-1);
            last?.scrollIntoView({block:'end'});
            return !!last;
        """) {}
    }

    fun showPlayer(expand: Boolean, onResult: (Boolean) -> Unit) {
        evaluateMusic(if (expand) "return !!expanded('handle') || click(collapsed('info'));"
        else "return !expanded('handle') || click(expanded('handle'));") { onResult(it == "true") }
    }

    fun changeMode(repeat: Boolean, onResult: (Boolean) -> Unit) {
        evaluateMusic("return click(expanded('${if (repeat) "repeat" else "shuffle"}'));") { onResult(it == "true") }
    }

    private fun evaluateMusic(body: String, onResult: (String?) -> Unit) {
        val view = browser
        val url = view?.url
        if (view == null || url == null || !isMobileMusic(Uri.parse(url))) return onResult(null)
        val generation = documentGeneration
        view.evaluateJavascript(musicScript(body)) { result ->
            onResult(result.takeIf { browser === view && generation == documentGeneration && view.url == url })
        }
    }

    fun readControls(onResult: (VkPlayerControls?) -> Unit) {
        val view = browser
        val url = view?.url
        if (view == null || url == null || !isMobileMusic(Uri.parse(url))) {
            onResult(null)
            return
        }

        val generation = documentGeneration
        view.evaluateJavascript(readPlayerControls) { result ->
            val controls = if (browser === view && documentGeneration == generation && view.url == url &&
                result?.startsWith("[") == true
            ) {
                try {
                    val flags = JSONArray(result)
                    VkPlayerControls(flags.getBoolean(0), flags.getBoolean(1), flags.getBoolean(2), flags.getBoolean(3))
                } catch (_: JSONException) {
                    null
                }
            } else null
            onResult(controls)
        }
    }

    fun sendPlayerCommand(command: VkPlayerCommand, percent: Int = 0, onResult: (Boolean) -> Unit) {
        val view = browser
        val url = view?.url
        if (view == null || url == null || !isMobileMusic(Uri.parse(url)) || percent !in 0..100) {
            onResult(false)
            return
        }

        val generation = documentGeneration
        if (command == VkPlayerCommand.PLAY || command == VkPlayerCommand.TOGGLE_PLAYBACK ||
            command == VkPlayerCommand.NEXT || command == VkPlayerCommand.PREVIOUS
        ) {
            setPlaybackRequested(view, true)
        }
        fun isCurrent() = browser === view && documentGeneration == generation && view.url == url
        fun evaluate(canExpand: Boolean) {
            if (!isCurrent()) return
            view.evaluateJavascript(command.script(percent, canExpand)) { result ->
                if (!isCurrent()) return@evaluateJavascript
                when (result) {
                    "\"sent\"" -> onResult(true)
                    "\"layoutChanged\"" -> view.postDelayed({ evaluate(false) }, 350)
                    else -> onResult(tapPlayerControl(view, result, startsPlayback = command == VkPlayerCommand.PLAY_FIRST))
                }
            }
        }
        evaluate(true)
    }

    private fun setPlaybackRequested(view: WebView, requested: Boolean) {
        playbackRequested = requested
        if (canMute) {
            WebViewCompat.setAudioMuted(view, !requested)
        }
    }

    private fun tapPlayerControl(view: WebView, result: String?, startsPlayback: Boolean): Boolean {
        if (result?.startsWith("[") != true || !view.isShown || !view.hasWindowFocus()) return false
        val point = try {
            JSONArray(result)
        } catch (_: JSONException) {
            return false
        }
        val x = point.optDouble(0)
        val y = point.optDouble(1)
        if (point.length() != 2 || x !in 0.0..<1.0 || y !in 0.0..<1.0) return false
        if (startsPlayback) setPlaybackRequested(view, true)
        val start = SystemClock.uptimeMillis()
        val down = MotionEvent.obtain(start, start, MotionEvent.ACTION_DOWN, (x * view.width).toFloat(), (y * view.height).toFloat(), 0)
        val up = MotionEvent.obtain(start, start, MotionEvent.ACTION_UP, down.x, down.y, 0)
        return try {
            view.dispatchTouchEvent(down) && view.dispatchTouchEvent(up)
        } finally {
            down.recycle()
            up.recycle()
        }
    }

    fun goBack() {
        browser?.let { if (it.canGoBack()) it.goBack() }
    }

    fun close() {
        val view = browser ?: return
        browser = null
        canGoBack = false
        removeView(view)
        view.destroy()
    }

    private fun open(url: String, keepCollectionRequest: Boolean = false): Boolean {
        val view = browser ?: return false
        signOutRequested = false
        documentGeneration++
        music = null
        musicRoute = false
        if (!keepCollectionRequest) collectionRequested = false
        view.loadUrl(url)
        return true
    }

    private fun isVkOrigin(uri: Uri): Boolean =
        uri.scheme == "https" && uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
            uri.host in vkHosts

    private fun isMobileMusic(uri: Uri): Boolean = isVkOrigin(uri) &&
        (uri.host == "m.vk.ru" || uri.host == "m.vk.com") &&
        uri.path?.matches(musicPath) == true

    private companion object {
        val vkHosts = setOf("vk.ru", "vk.com", "m.vk.ru", "m.vk.com", "id.vk.ru", "id.vk.com", "login.vk.ru")
        val mobileOrigins = setOf("https://m.vk.ru", "https://m.vk.com")
        val musicPath = Regex("/audio(?:s-?\\d+)?/?")
    }
}
