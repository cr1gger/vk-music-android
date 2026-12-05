package local.vkprototype.vkweb

import org.json.JSONObject

internal enum class MusicSource { COLLECTION, CHART, SEARCH }

internal data class MusicRow(
    val key: String,
    val index: Int,
    val title: String,
    val artist: String,
    val duration: String,
    val saved: Boolean? = null,
)

internal data class OnlinePlayer(
    val title: String,
    val artist: String,
    val position: Float?,
    val buffered: Float?,
    val elapsed: String,
    val remaining: String,
    val canSeek: Boolean,
    val playing: Boolean,
    val expanded: Boolean,
    val cover: String?,
    val shuffle: Boolean?,
    val repeat: Boolean?,
)

internal data class MusicSnapshot(
    val source: MusicSource?,
    val query: String,
    val rows: List<MusicRow>,
    val player: OnlinePlayer?,
)

internal fun parseMusicSnapshot(json: JSONObject): MusicSnapshot {
    val source = MusicSource.entries.find { it.name == json.optString("source") }
    val tracks = json.optJSONArray("rows")
    val rows = buildList {
        for (index in 0 until (tracks?.length() ?: 0).coerceAtMost(1_000)) {
            val item = tracks?.optJSONObject(index) ?: continue
            val key = item.optString("key")
            val title = item.optString("title").trim()
            if (key.isBlank() || key.length > 200 || title.isBlank()) continue
            add(MusicRow(key, index, title.take(300), item.optString("artist").take(300),
                item.optString("duration").take(20), item.opt("saved") as? Boolean))
        }
    }
    val player = json.optJSONObject("player")?.let { item ->
        val title = item.optString("title").trim()
        if (title.isEmpty()) return@let null
        fun fraction(key: String) = item.optDouble(key).takeIf { it in 0.0..1.0 }?.toFloat()
        OnlinePlayer(title.take(300), item.optString("artist").take(300), fraction("position"),
            fraction("buffered"), item.optString("elapsed").take(12), item.optString("remaining").take(12),
            item.optBoolean("canSeek"), item.optBoolean("playing"),
            item.optBoolean("expanded"), item.optString("cover").takeIf { it.isNotBlank() && it.length <= 2048 },
            item.opt("shuffle") as? Boolean, item.opt("repeat") as? Boolean)
    }
    return MusicSnapshot(source, json.optString("query").take(160), rows, player)
}

internal const val COLLECTION_ROWS = ".AudioBlock_music_audios .AudioPlaylistRoot > .audio_item[data-id]"

internal fun fetchCollectionScript(generation: Int, more: Boolean = false, preview: Boolean = false): String = """
    (async () => {
        if (window.vkAndroidCollectionLoading) return;
        const more = $more;
        const snapshot = {version: 1, generation: $generation, collectionData: true, preview: $preview,
            more, source: 'COLLECTION', rows: []};
        const url = more ? window.vkAndroidCollectionNext : '/audio?section=my';
        if (!url) return;
        window.vkAndroidCollectionLoading = true;
        try {
            const response = await fetch(url, {
                method: 'POST', credentials: 'same-origin', redirect: 'error',
                headers: {'Content-Type': 'application/x-www-form-urlencoded', 'X-Requested-With': 'XMLHttpRequest'},
                body: more ? '_ajax=1' : 'section=my', signal: AbortSignal.timeout(6000)
            });
            if (!response.ok) return;
            const data = await response.json();
            const html = more ? data.data?.[0]?.[0] : data.html;
            if (typeof html !== 'string') return;
            const template = document.createElement('template');
            template.innerHTML = html;
            const text = (node, selector, limit) => (node.querySelector(selector)?.textContent || '').trim().slice(0, limit);
            const selector = more ? '.audio_item[data-id]' : '$COLLECTION_ROWS';
            snapshot.rows = Array.from(template.content.querySelectorAll(selector)).slice(0, 1000).map(el => ({
                key: el.dataset.id, title: text(el, '.ai_title', 300), artist: text(el, '.ai_artist', 300),
                duration: text(el, '.ai_dur', 20)
            }));
            if (more) template.innerHTML = typeof data.data?.[0]?.[1] === 'string' ? data.data[0][1] : '';
            const href = template.content.querySelector('a.AudioSection__showMore--my')?.getAttribute('href');
            const next = href ? new URL(href, location.href) : null;
            if (!$preview) {
                window.vkAndroidCollectionNext = next?.origin === location.origin && /^\/audios\d+$/.test(next.pathname) &&
                    next.searchParams.get('section') === 'my' && next.searchParams.has('start_from') ? next.href : null;
            }
            snapshot.loaded = true;
        } catch (_) {
            snapshot.loaded = false;
        } finally {
            window.vkAndroidCollectionLoading = false;
            window.vkAndroidMusic.postMessage(JSON.stringify(snapshot));
        }
    })()
""".trimIndent()

internal fun musicScript(body: String): String = """
    (() => {
        if (!['https://m.vk.ru', 'https://m.vk.com'].includes(location.origin) ||
            !/^\/audio(?:s-?\d+)?\/?$/.test(location.pathname)) return false;
        const params = new URLSearchParams(location.search);
        const query = params.get('q') || '';
        const select = (s) => [...document.querySelectorAll(s)];
        const shown = (el) => !!el && el.getClientRects().length > 0;
        const enabled = (el) => shown(el) && !el.disabled && el.getAttribute('aria-disabled') !== 'true';
        const clean = (el) => (el?.textContent || '').trim().slice(0, 300);
        const chart = select('h1,h2,h3,[role=heading],.AudioPlaylistHeader__title')
            .some(el => clean(el) === 'Россия: Топ-100');
        const searchSelector = '[class*="MusicAudios__musicCell"]';
        const chartRows = select('.AudioPlaylistRoot > .audio_item[data-id]');
        const source = chart && chartRows.length > 0 ? 'CHART' : query ? 'SEARCH' :
            params.get('section') === 'my' ? 'COLLECTION' : null;
        const nodes = source === 'CHART' ? chartRows : source === 'COLLECTION' ?
            select('$COLLECTION_ROWS') :
            source === 'SEARCH' ? select(searchSelector) : [];
        const identify = (el, i) => el.dataset.id || 'result-' + i;
        const titleOf = (el) => clean(el.querySelector('.ai_title,[class~="vkit-doavFO"]'));
        const artistOf = (el) => clean(el.querySelector('.ai_artist,[class~="vkit-y0S8YC"]'));
        const expanded = (part) => select('.AudioPlayerBottom--expanded .AudioPlayerBottomExpanded__' + part).find(shown);
        const collapsed = (part) => select('.AudioPlayerBottom--collapsed .AudioPlayerBottomCollapsed__' + part).find(shown);
        const click = (el) => { if (!enabled(el)) return false; el.click(); return true; };
        const searchMembership = window.vkAndroidSearchMembership ??= new WeakMap();
        $body
    })()
""".trimIndent()

internal fun musicSnapshotScript(generation: Int): String = musicScript("""
    if (!window.vkAndroidMusic) return false;
    const bar = expanded('progressBar');
    const slider = bar?.matches('[role=slider]') ? bar : bar?.querySelector('[role=slider]');
    const fraction = (el) => {
        const value = Number(el?.getAttribute('aria-valuenow'));
        const max = Number(el?.getAttribute('aria-valuemax'));
        return el && max > 0 && value >= 0 && value <= max ? value / max : null;
    };
    const mode = (el) => {
        const pressed = el?.getAttribute('aria-pressed');
        if (!el) return null;
        if (pressed === 'true' || pressed === 'false') return pressed === 'true';
        return [...el.classList].some(c => c.endsWith('--active'));
    };
    const title = clean(expanded('title') || collapsed('title'));
    const cover = expanded('photoImage')?.style.backgroundImage.match(/^url\(["']?(https:[^"')]+)["']?\)$/)?.[1];
    const loaded = expanded('progressLoaded')?.style.width || '';
    const rows = nodes.slice(0, 1000).map((el, i) =>
        source === 'COLLECTION' && el.classList.contains('ai_deleted') ? null : ({
        key: identify(el, i), title: titleOf(el), artist: artistOf(el),
        duration: clean(el.querySelector('.ai_dur')).slice(0, 20),
        saved: source === 'CHART' ? el.classList.contains('ai_added') :
            source === 'SEARCH' ? searchMembership.get(el) : undefined
    }));
    window.vkAndroidMusic.postMessage(JSON.stringify({
        version: 1, generation: $generation, source, query: query.slice(0, 160), rows,
        player: title ? {
            title, artist: clean(expanded('performer') || collapsed('performer')),
            position: fraction(slider), buffered: loaded.endsWith('%') ? Number.parseFloat(loaded) / 100 : null,
            elapsed: clean(expanded('progressTimeListened')), remaining: clean(expanded('progressTimeRemained')),
            canSeek: enabled(bar) && !bar.classList.contains('AudioPlayerBottomExpanded__progressBar--disabled'),
            playing: enabled(expanded('pause') || collapsed('pause')),
            expanded: !!expanded('handle'), cover, shuffle: mode(expanded('shuffle')), repeat: mode(expanded('repeat'))
        } : null
    }));
    return true;
""")
