package local.vkprototype.ui

import android.content.Context
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.vkprototype.BuildConfig
import local.vkprototype.data.AvailableRelease
import local.vkprototype.data.readLatestRelease
import local.vkprototype.playback.PlaybackProbeService
import local.vkprototype.vkweb.MusicRow
import local.vkprototype.vkweb.MusicSource
import local.vkprototype.vkweb.OnlinePlayer
import local.vkprototype.vkweb.VkPlayerCommand
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import org.json.JSONException
import kotlin.math.roundToInt

private val Context.settingsStore by preferencesDataStore("settings")
private val themeKey = stringPreferencesKey("theme")
private val checkpointKey = stringPreferencesKey("checkpoint")
private val accent = Color(0xFF087F71)

@Composable
internal fun MusicScreen(owner: PlaybackProbeService?, lifecycle: Lifecycle, toggleProbe: () -> Unit) {
    val context = LocalContext.current.applicationContext
    val theme by remember(context) { context.settingsStore.data.map { it[themeKey] ?: "Системная" } }
        .collectAsState("Системная")
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val dark = theme == "Тёмная" || (theme == "Системная" && isSystemInDarkTheme())
    val session = owner?.session
    val snapshot = session?.music
    val player = snapshot?.player
    val checkpoint by remember(context) { context.settingsStore.data.map { it[checkpointKey] } }.collectAsState(null)
    val savedStates = rememberSaveableStateHolder()
    var source by rememberSaveable { mutableStateOf(MusicSource.COLLECTION) }
    var tab by rememberSaveable { mutableStateOf("Музыка") }
    var showWeb by rememberSaveable { mutableStateOf(false) }
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf<String?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var pendingRestore by remember { mutableStateOf<Pair<MusicRow, Int>?>(null) }
    var availableRelease by remember { mutableStateOf<AvailableRelease?>(null) }
    var checkingRelease by remember { mutableStateOf(false) }

    fun select(next: MusicSource) {
        source = next
        notice = null
        pendingRestore = null
        loading = true
        showWeb = false
        when (next) {
            MusicSource.COLLECTION -> session?.openCollection()
            MusicSource.CHART -> if (snapshot?.source != next) session?.openChart()
            MusicSource.SEARCH -> if (query.isNotBlank() && snapshot?.query != query) session?.search(query)
        }
    }

    fun switchWeb() {
        if (showWeb) select(source)
        else {
            showWeb = true
            session?.openHome()
        }
    }

    fun fullPlayer(open: Boolean) {
        showPlayer = open
        session?.showPlayer(open) { if (!it && open) notice = "Плеер VK не развернулся" }
    }

    fun command(command: VkPlayerCommand, percent: Int = 0) {
        notice = null
        session?.sendPlayerCommand(command, percent) {
            if (!it) notice = "Команда VK сейчас недоступна"
        }
    }

    LaunchedEffect(session) {
        if (session == null) return@LaunchedEffect
        if (!showWeb) select(source)
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                session.refreshMusic()
                delay(800)
            }
        }
    }

    val matching = snapshot?.source == source && (source != MusicSource.SEARCH || snapshot.query == query)
    val currentPlayer by rememberUpdatedState(player)
    val currentSnapshot by rememberUpdatedState(snapshot)
    LaunchedEffect(session) {
        if (session == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                delay(10_000)
                val playing = currentPlayer ?: continue
                val state = currentSnapshot ?: continue
                if (!playing.canSeek || state.source == MusicSource.SEARCH) continue
                val percent = playing.position?.times(100)?.roundToInt() ?: continue
                val row = state.rows.singleOrNull { it.title == playing.title && it.artist == playing.artist } ?: continue
                context.settingsStore.edit { it[checkpointKey] = "${state.source?.name}:$percent:${row.key}" }
            }
        }
    }
    LaunchedEffect(pendingRestore, session) {
        val (row, percent) = pendingRestore ?: return@LaunchedEffect
        repeat(30) {
            val now = currentPlayer
            if (now?.title == row.title && now.artist == row.artist && now.playing) {
                command(VkPlayerCommand.SEEK, percent)
                pendingRestore = null
                return@LaunchedEffect
            }
            delay(500)
        }
        pendingRestore = null
        notice = "VK не подтвердил воспроизведение сохранённого трека"
    }
    LaunchedEffect(source, query, matching, snapshot?.rows?.size) {
        if (matching && snapshot?.rows?.isNotEmpty() == true) loading = false
        else {
            delay(7_000)
            loading = false
        }
    }
    BackHandler(showPlayer || tab != "Музыка" || showWeb) {
        when {
            showPlayer -> fullPlayer(false)
            tab != "Музыка" -> tab = "Музыка"
            else -> switchWeb()
        }
    }

    MaterialTheme(colorScheme = if (dark) darkColorScheme(primary = Color(0xFF79DAC8))
        else lightColorScheme(primary = accent, background = Color(0xFFF7F9F8), surface = Color(0xFFF7F9F8))) {
        Box(Modifier.fillMaxSize().safeDrawingPadding()) {
            if (owner != null) key(owner, generation) {
                AndroidView(
                    factory = { FrameLayout(it).also(owner::attach) },
                    modifier = Modifier.fillMaxSize().padding(top = 56.dp),
                    update = { owner.session?.showWebContent(showWeb && tab == "Музыка") },
                    onRelease = owner::detach,
                )
            }
            if (showWeb && tab == "Музыка") {
                Surface(Modifier.fillMaxWidth()) {
                    Row(Modifier.height(56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("ВКонтакте", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = ::switchWeb) { Text("К музыке") }
                    }
                }
            } else {
                Surface(Modifier.fillMaxSize()) {
                    Column {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(tab, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
                            if (tab == "Музыка") TextButton(onClick = ::switchWeb) { Text("Аккаунт VK") }
                        }
                        Box(Modifier.weight(1f).fillMaxWidth()) {
                            when (tab) {
                                "Сообщения" -> Text("Сообщения появятся в следующей версии.", Modifier.padding(24.dp))
                                "Настройки" -> Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                    Text("Тема", style = MaterialTheme.typography.titleMedium)
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf("Системная", "Светлая", "Тёмная").forEach { option ->
                                            FilterChip(theme == option,
                                                { scope.launch { context.settingsStore.edit { it[themeKey] = option } } },
                                                { Text(option) })
                                        }
                                    }
                                    OutlinedButton(onClick = { tab = "Музыка"; showWeb = true; session?.openHome() }) {
                                        Text("Управление аккаунтом VK")
                                    }
                                    TextButton(onClick = {
                                        try { toggleProbe() } catch (_: IllegalStateException) {
                                            notice = "Не удалось запустить фоновый сервис"
                                        }
                                    }, enabled = session?.available == true) {
                                        Text(if (owner?.foregroundActive == true) "Завершить фоновый тест" else "Включить фоновый тест")
                                    }
                                    Text("Версия ${BuildConfig.VERSION_NAME}")
                                    if (BuildConfig.RELEASE_REPOSITORY.isNotEmpty()) {
                                        TextButton(enabled = !checkingRelease, onClick = {
                                            checkingRelease = true
                                            availableRelease = null
                                            scope.launch {
                                                notice = try {
                                                    val release = readLatestRelease(BuildConfig.RELEASE_REPOSITORY)
                                                    if (release.code > BuildConfig.VERSION_CODE) {
                                                        availableRelease = release
                                                        null
                                                    } else "Установлена актуальная версия"
                                                } catch (_: IOException) {
                                                    "Не удалось проверить обновление"
                                                } catch (_: JSONException) {
                                                    "Сведения о выпуске повреждены"
                                                } finally {
                                                    checkingRelease = false
                                                }
                                            }
                                        }) { Text("Проверить обновление") }
                                        availableRelease?.let { release ->
                                            OutlinedButton(onClick = {
                                                val page = Uri.parse("https://github.com/${BuildConfig.RELEASE_REPOSITORY}" +
                                                    "/releases/tag/v${release.name}")
                                                try {
                                                    context.startActivity(Intent(Intent.ACTION_VIEW, page)
                                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                                                } catch (_: ActivityNotFoundException) {
                                                    notice = "Браузер недоступен"
                                                }
                                            }) { Text("Открыть выпуск ${release.name}") }
                                        }
                                    }
                                }
                                else -> Column {
                                    Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        listOf(MusicSource.COLLECTION to "Моя музыка", MusicSource.CHART to "Чарт",
                                            MusicSource.SEARCH to "Поиск").forEach { (item, label) ->
                                            FilterChip(source == item, { select(item) }, { Text(label) })
                                        }
                                    }
                                    if (source == MusicSource.SEARCH) {
                                        fun search() {
                                            query = draft.trim()
                                            focus.clearFocus()
                                            if (query.isNotBlank()) select(MusicSource.SEARCH)
                                        }
                                        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                                            verticalAlignment = Alignment.CenterVertically) {
                                            OutlinedTextField(draft, { draft = it.take(160) }, Modifier.weight(1f),
                                                singleLine = true, label = { Text("Трек или исполнитель") },
                                                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                                keyboardActions = KeyboardActions(onSearch = { search() }))
                                            TextButton(onClick = ::search, enabled = draft.isNotBlank()) { Text("Найти") }
                                        }
                                    }
                                    when {
                                        session == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                        session.status != null -> Column(Modifier.padding(20.dp)) {
                                            Text(session.status.orEmpty())
                                            OutlinedButton(onClick = {
                                                owner?.discardSession()
                                                generation++
                                            }) { Text("Открыть заново") }
                                        }
                                        !session.bridgeAvailable -> Text("Обновите Android System WebView.", Modifier.padding(20.dp))
                                        source == MusicSource.SEARCH && query.isBlank() -> Unit
                                        matching && snapshot.rows.isNotEmpty() -> savedStates.SaveableStateProvider(source.name) {
                                            Column {
                                                val resume = checkpoint?.split(':', limit = 3)
                                                val position = resume?.getOrNull(1)?.toIntOrNull()?.takeIf { it in 1..99 }
                                                val row = resume?.getOrNull(2)?.let { key ->
                                                    snapshot.rows.singleOrNull { it.key == key }
                                                }
                                                if (resume?.firstOrNull() == source.name && row != null && position != null &&
                                                    player?.playing != true && pendingRestore == null
                                                ) {
                                                    TextButton(onClick = {
                                                        session.playRow(source, snapshot.query, row) { sent ->
                                                            if (sent) pendingRestore = row to position
                                                            else notice = "Не удалось открыть сохранённый трек"
                                                        }
                                                    }) { Text("Продолжить · ${row.title}", maxLines = 1) }
                                                }
                                                MusicList(source, snapshot.rows, query, { session.loadMore(source) }) { track ->
                                                    notice = null
                                                    pendingRestore = null
                                                    session.playRow(source, snapshot.query, track) {
                                                        if (!it) notice = "Трек сейчас недоступен в VK"
                                                    }
                                                }
                                            }
                                        }
                                        loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                        else -> Column(Modifier.padding(20.dp)) {
                                            Text(if (source == MusicSource.SEARCH && matching) "Ничего не найдено."
                                            else if (matching) "В списке пока нет треков."
                                            else "Не удалось получить список VK. Проверьте вход в аккаунт.")
                                            TextButton(onClick = { select(source) }) { Text("Повторить") }
                                            TextButton(onClick = ::switchWeb) { Text("Открыть VK") }
                                        }
                                    }
                                }
                            }
                        }
                        notice?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                            color = MaterialTheme.colorScheme.error) }
                        if (player != null) {
                            Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(18.dp),
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 5.dp)) {
                                Row(Modifier.fillMaxWidth().padding(start = 14.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Column(Modifier.weight(1f).clickable { fullPlayer(true) }.padding(vertical = 10.dp)) {
                                        Text(player.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(player.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(onClick = { command(VkPlayerCommand.TOGGLE_PLAYBACK) }) {
                                        Text(if (player.playing) "Пауза" else "Играть")
                                    }
                                }
                            }
                        }
                        NavigationBar {
                            listOf("Музыка", "Сообщения", "Настройки").forEach { item ->
                                NavigationBarItem(selected = tab == item, onClick = { tab = item },
                                    icon = { Text(when (item) { "Музыка" -> "♫"; "Сообщения" -> "▤"; else -> "⚙" }) },
                                    label = { Text(item) })
                            }
                        }
                    }
                }
            }
        }

        if (showPlayer) Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column {
                TextButton(onClick = { fullPlayer(false) }, modifier = Modifier.padding(start = 16.dp)) {
                    Text("К списку")
                }
                PlayerPanel(player, ::command) { repeat ->
                    session?.changeMode(repeat) { if (!it) notice = "Режим VK недоступен" }
                }
            }
        }
    }
}

@Composable
private fun MusicList(source: MusicSource, rows: List<MusicRow>, query: String, loadMore: () -> Unit,
                      play: (MusicRow) -> Unit) {
    var count by rememberSaveable(source, query) { mutableIntStateOf(25) }
    LazyColumn(contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 10.dp)) {
        itemsIndexed(rows.take(count), key = { _, row -> "${row.index}-${row.key}" }) { index, row ->
            ListItem(
                headlineContent = { Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                supportingContent = row.artist.takeIf(String::isNotBlank)?.let { { Text(it, maxLines = 1) } },
                leadingContent = {
                    Box(Modifier.size(42.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(12.dp)),
                        contentAlignment = Alignment.Center) {
                        Text(if (source == MusicSource.CHART) "${index + 1}" else "♫",
                            color = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                },
                trailingContent = { if (row.duration.isNotBlank()) Text(row.duration) else Text("▶") },
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                modifier = Modifier.clickable { play(row) },
            )
        }
        if (count < rows.size || source == MusicSource.COLLECTION || source == MusicSource.CHART && rows.size < 100) {
            item {
                TextButton(onClick = {
                    if (count >= rows.size) loadMore()
                    count += 25
                }) { Text("Показать ещё") }
            }
        }
    }
}

@Composable
private fun PlayerPanel(player: OnlinePlayer?, command: (VkPlayerCommand, Int) -> Unit, mode: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (player == null) {
            Text("Плеер VK пока недоступен")
            return@Column
        }
        AlbumArt(player.cover)
        Text(player.title, style = MaterialTheme.typography.headlineSmall)
        Text(player.artist, style = MaterialTheme.typography.bodyLarge)
        var seek by remember(player.title, player.artist) { mutableStateOf<Float?>(null) }
        val position = player.position
        if (position != null) {
            player.buffered?.let { LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth()) }
            Slider(seek ?: position, { seek = it }, enabled = player.canSeek, onValueChangeFinished = {
                seek?.let { command(VkPlayerCommand.SEEK, (it * 100).roundToInt()) }
                seek = null
            })
        } else Text("Позиция недоступна")
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            TextButton(onClick = { command(VkPlayerCommand.PREVIOUS, 0) }) { Text("Предыдущий") }
            Button(onClick = { command(VkPlayerCommand.TOGGLE_PLAYBACK, 0) }) {
                Text(if (player.playing) "Пауза" else "Играть")
            }
            TextButton(onClick = { command(VkPlayerCommand.NEXT, 0) }) { Text("Следующий") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(player.shuffle == true, { mode(false) }, { Text("Перемешать") }, enabled = player.shuffle != null)
            FilterChip(player.repeat == true, { mode(true) }, { Text("Повтор") }, enabled = player.repeat != null)
        }
        Text("Очередь", style = MaterialTheme.typography.titleMedium)
        if (player.queue.isEmpty()) Text("Очередь недоступна в текущем режиме")
        else LazyColumn(Modifier.heightIn(max = 200.dp)) {
            itemsIndexed(player.queue) { _, title -> Text(title, Modifier.padding(vertical = 6.dp)) }
        }
    }
}

@Composable
private fun AlbumArt(url: String?) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, url) {
        value = null
        if (url == null) return@produceState
        value = withContext(Dispatchers.IO) {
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
    }
    bitmap?.let {
        Image(it.asImageBitmap(), contentDescription = "Обложка", modifier = Modifier
            .fillMaxWidth().height(220.dp), contentScale = ContentScale.Fit)
    }
}
