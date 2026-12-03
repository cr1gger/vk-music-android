package local.vkprototype.ui

import android.content.Context
import android.app.Activity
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
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import local.vkprototype.BuildConfig
import local.vkprototype.R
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

@Composable
internal fun MusicScreen(owner: PlaybackProbeService?, lifecycle: Lifecycle, toggleProbe: () -> Unit) {
    val uiContext = LocalContext.current
    val context = uiContext.applicationContext
    val theme by remember(context) { context.settingsStore.data.map { it[themeKey] ?: "Системная" } }
        .collectAsState("Системная")
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val dark = theme == "Тёмная" || (theme == "Системная" && isSystemInDarkTheme())
    LaunchedEffect(dark) {
        val window = (uiContext as? Activity)?.window ?: return@LaunchedEffect
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }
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

    MaterialTheme(colorScheme = if (dark) darkColorScheme(
        primary = Color(0xFFC9BAFF), onPrimary = Color(0xFF221054),
        primaryContainer = Color(0xFF38285F), onPrimaryContainer = Color(0xFFE9E0FF),
        surface = Color(0xFF13121B), surfaceContainer = Color(0xFF201E2A),
        surfaceContainerHigh = Color(0xFF2C2838), onSurface = Color(0xFFF4EFFB),
        onSurfaceVariant = Color(0xFFCAC3D4),
    ) else lightColorScheme(
        primary = Color(0xFF5736A1), onPrimary = Color.White,
        primaryContainer = Color(0xFFE9DFFF), onPrimaryContainer = Color(0xFF2D175F),
        surface = Color(0xFFFBF9FF), surfaceContainer = Color(0xFFF1EDF8),
        surfaceContainerHigh = Color(0xFFEAE3F3), onSurface = Color(0xFF20192C),
        onSurfaceVariant = Color(0xFF5C5367),
    )) {
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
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
                            Text(tab, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium,
                                fontWeight = FontWeight.Bold)
                            if (tab == "Музыка") IconButton(onClick = ::switchWeb) {
                                Icon(Icons.Default.AccountCircle, "Аккаунт VK")
                            }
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
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).selectableGroup()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp)) {
                                        listOf(MusicSource.COLLECTION to "Моя музыка", MusicSource.CHART to "Чарт",
                                            MusicSource.SEARCH to "Поиск").forEach { (item, label) ->
                                            val selected = source == item
                                            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                                .selectable(selected, role = Role.Tab, onClick = { select(item) })
                                                .heightIn(min = 48.dp).padding(horizontal = 5.dp, vertical = 9.dp),
                                                contentAlignment = Alignment.Center) {
                                                Text(label, style = MaterialTheme.typography.labelLarge,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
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
                                                singleLine = true, placeholder = { Text("Трек или исполнитель") },
                                                leadingIcon = { Icon(Icons.Default.Search, null) },
                                                shape = RoundedCornerShape(16.dp),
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
                                                MusicList(source, snapshot.rows, query, player, { session.loadMore(source) }) { track ->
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
                            MiniPlayer(player, { fullPlayer(true) }, ::command)
                        }
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainer) {
                            listOf("Музыка", "Сообщения", "Настройки").forEach { item ->
                                NavigationBarItem(selected = tab == item, onClick = { tab = item },
                                    icon = {
                                        when (item) {
                                            "Музыка" -> Text("♫", style = MaterialTheme.typography.titleLarge)
                                            "Сообщения" -> Icon(Icons.Default.Email, null)
                                            else -> Icon(Icons.Default.Settings, null)
                                        }
                                    },
                                    label = { Text(item) })
                            }
                        }
                    }
                }
            }
        }

        if (showPlayer) Surface(Modifier.fillMaxSize().safeDrawingPadding()) {
            Column {
                IconButton(onClick = { fullPlayer(false) }, modifier = Modifier.padding(start = 12.dp)) {
                    Icon(Icons.Default.KeyboardArrowDown, "К списку")
                }
                notice?.let { Text(it, Modifier.padding(horizontal = 24.dp), color = MaterialTheme.colorScheme.error) }
                PlayerPanel(player, ::command) { repeat ->
                    session?.changeMode(repeat) { if (!it) notice = "Режим VK недоступен" }
                }
            }
        }
    }
}

@Composable
private fun MusicList(source: MusicSource, rows: List<MusicRow>, query: String, player: OnlinePlayer?,
                      loadMore: () -> Unit, play: (MusicRow) -> Unit) {
    var count by rememberSaveable(source, query) { mutableIntStateOf(25) }
    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
        itemsIndexed(rows.take(count), key = { _, row -> "${row.index}-${row.key}" }) { index, row ->
            val current = player?.title == row.title && player.artist == row.artist
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (current) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent)
                    .clickable(role = Role.Button) { play(row) }.heightIn(min = 60.dp)
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Box(
                    Modifier.size(36.dp).background(
                        if (current) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer,
                        RoundedCornerShape(9.dp),
                    ),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(if (source == MusicSource.CHART) "${index + 1}" else "♫",
                        style = MaterialTheme.typography.labelLarge,
                        color = if (current) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Column(Modifier.weight(1f)) {
                    Text(row.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium,
                        color = if (current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
                    if (row.artist.isNotBlank()) Text(row.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (row.duration.isNotBlank() && row.duration != "0:00") Text(row.duration, style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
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
private fun MiniPlayer(player: OnlinePlayer, open: () -> Unit, command: (VkPlayerCommand, Int) -> Unit) {
    Surface(
        Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(18.dp),
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Row(Modifier.weight(1f).clip(RoundedCornerShape(12.dp))
                .clickable(onClickLabel = "Открыть плеер", role = Role.Button, onClick = open)
                .padding(start = 2.dp, end = 8.dp, top = 4.dp, bottom = 4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(10.dp)),
                    contentAlignment = Alignment.Center) {
                    Text("♫", color = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Column(Modifier.weight(1f)) {
                    Text(player.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = FontWeight.SemiBold)
                    if (player.artist.isNotBlank()) Text(player.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            IconButton(onClick = { command(if (player.playing) VkPlayerCommand.PAUSE else VkPlayerCommand.PLAY, 0) }) {
                PlayIcon(player.playing, Modifier.size(28.dp))
            }
            IconButton(onClick = { command(VkPlayerCommand.NEXT, 0) }) {
                Icon(painterResource(R.drawable.playback_next), "Следующий трек", Modifier.size(27.dp))
            }
        }
    }
}

@Composable
private fun PlayIcon(playing: Boolean, modifier: Modifier) {
    if (playing) Icon(painterResource(R.drawable.playback_pause), "Пауза", modifier)
    else Icon(Icons.Default.PlayArrow, "Воспроизвести", modifier)
}

@Composable
@OptIn(ExperimentalMaterial3Api::class)
private fun PlayerPanel(player: OnlinePlayer?, command: (VkPlayerCommand, Int) -> Unit, mode: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (player == null) {
            Text("Плеер VK пока недоступен")
            return@Column
        }
        AlbumArt(player.cover, Modifier.align(Alignment.CenterHorizontally)
            .widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f))
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(player.title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (player.artist.isNotBlank()) Text(player.artist, style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        var seek by remember(player.title, player.artist) { mutableStateOf<Float?>(null) }
        val position = player.position
        if (position != null) {
            Column {
                Slider(
                    seek ?: position, { seek = it }, enabled = player.canSeek,
                    onValueChangeFinished = {
                        seek?.let { command(VkPlayerCommand.SEEK, (it * 100).roundToInt()) }
                        seek = null
                    },
                    thumb = {
                        Box(Modifier.size(12.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                    },
                    track = { state ->
                        Box(Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                            player.buffered?.let {
                                Box(Modifier.fillMaxWidth(it).fillMaxHeight().background(MaterialTheme.colorScheme.outline))
                            }
                            Box(Modifier.fillMaxWidth(state.value).fillMaxHeight()
                                .background(MaterialTheme.colorScheme.primary))
                        }
                    },
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(player.elapsed, style = MaterialTheme.typography.labelMedium)
                    Text(player.remaining, style = MaterialTheme.typography.labelMedium)
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(20.dp, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { command(VkPlayerCommand.PREVIOUS, 0) }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.playback_previous), "Предыдущий трек", Modifier.size(32.dp))
            }
            FilledIconButton(onClick = { command(if (player.playing) VkPlayerCommand.PAUSE else VkPlayerCommand.PLAY, 0) },
                modifier = Modifier.size(72.dp), shape = CircleShape) {
                PlayIcon(player.playing, Modifier.size(38.dp))
            }
            IconButton(onClick = { command(VkPlayerCommand.NEXT, 0) }, modifier = Modifier.size(56.dp)) {
                Icon(painterResource(R.drawable.playback_next), "Следующий трек", Modifier.size(32.dp))
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally)) {
            FilterChip(player.shuffle == true, { mode(false) }, { Text("Перемешать") }, enabled = player.shuffle != null)
            FilterChip(player.repeat == true, { mode(true) }, { Text("Повтор") }, enabled = player.repeat != null)
        }
    }
}

@Composable
private fun AlbumArt(url: String?, modifier: Modifier) {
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
    Box(modifier.clip(RoundedCornerShape(24.dp)).background(MaterialTheme.colorScheme.primaryContainer),
        contentAlignment = Alignment.Center) {
        val art = bitmap
        if (art != null) {
            Image(art.asImageBitmap(), contentDescription = "Обложка", modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop)
        } else {
            Text("♫", style = MaterialTheme.typography.displayMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
        }
    }
}
