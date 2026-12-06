package local.vkprototype.ui

import android.content.Context
import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Delete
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
import androidx.core.content.FileProvider
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.withResumed
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import local.vkprototype.BuildConfig
import local.vkprototype.R
import local.vkprototype.data.AvailableRelease
import local.vkprototype.data.downloadReleaseApk
import local.vkprototype.data.loadTrackArtwork
import local.vkprototype.data.readLatestRelease
import local.vkprototype.playback.PlaybackProbeService
import local.vkprototype.vkweb.MusicRow
import local.vkprototype.vkweb.MusicSource
import local.vkprototype.vkweb.OnlinePlayer
import local.vkprototype.vkweb.VkPlayerCommand
import java.io.File
import java.io.IOException
import org.json.JSONException
import kotlin.math.roundToInt

private val Context.settingsStore by preferencesDataStore("settings")
private val themeKey = stringPreferencesKey("theme")

@Composable
internal fun MusicScreen(owner: PlaybackProbeService?, lifecycle: Lifecycle) {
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
    val offline = owner?.offline
    val localTrack = offline?.track
    val player = offline?.state ?: snapshot?.player
    val loginInProgress = session?.loginInProgress == true
    val loginRequired = session?.loginRequired == true
    val signingOut = session?.signingOut == true
    val savedStates = rememberSaveableStateHolder()
    var source by rememberSaveable { mutableStateOf(MusicSource.COLLECTION) }
    var favoritesSelected by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableStateOf("Музыка") }
    val showLogin = loginInProgress && session?.loginPageVisible == true && tab == "Музыка" && !favoritesSelected
    var showPlayer by rememberSaveable { mutableStateOf(false) }
    var draft by rememberSaveable { mutableStateOf("") }
    var query by rememberSaveable { mutableStateOf("") }
    var loading by remember { mutableStateOf(true) }
    var notice by remember { mutableStateOf<String?>(null) }
    var pendingRemoval by remember(session) { mutableStateOf<MusicRow?>(null) }
    var generation by remember { mutableIntStateOf(0) }
    var availableRelease by remember { mutableStateOf<AvailableRelease?>(null) }
    var checkingRelease by remember { mutableStateOf(false) }

    var downloadProgress by remember { mutableStateOf<Int?>(null) }
    var updateApkPath by rememberSaveable { mutableStateOf<String?>(null) }

    fun openUpdateInstaller() {
        val apk = updateApkPath?.let(::File)
        if (apk?.isFile != true) {
            updateApkPath = null
            notice = "Файл обновления недоступен. Скачайте его снова"
            return
        }
        try {
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.updates", apk)
            uiContext.startActivity(Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            })
        } catch (_: ActivityNotFoundException) {
            notice = "Установщик Android недоступен"
        } catch (_: SecurityException) {
            notice = "Android заблокировал запуск установки"
        }
    }

    val allowUpdateInstall = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.packageManager.canRequestPackageInstalls()) openUpdateInstaller()
        else notice = "Разрешите установку из этого приложения в настройках Android"
    }

    fun installUpdate() {
        if (context.packageManager.canRequestPackageInstalls()) {
            openUpdateInstaller()
        } else {
            try {
                allowUpdateInstall.launch(Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.fromParts("package", context.packageName, null),
                ))
            } catch (_: ActivityNotFoundException) {
                notice = "Настройки разрешения установки недоступны"
            } catch (_: SecurityException) {
                notice = "Android заблокировал запрос разрешения установки"
            }
        }
    }

    fun select(next: MusicSource) {
        favoritesSelected = false
        if (loginInProgress || loginRequired || signingOut || session?.trackActionPending == true) return
        source = next
        notice = null
        loading = true
        when (next) {
            MusicSource.COLLECTION -> session?.openCollection()
            MusicSource.CHART -> if (snapshot?.source != next) session?.openChart()
            MusicSource.SEARCH -> if (query.isNotBlank() && snapshot?.query != query) session?.search(query)
        }
    }

    fun openLogin() {
        notice = null
        session?.openLogin()
    }

    fun fullPlayer(open: Boolean) {
        showPlayer = open
        if (localTrack == null) session?.showPlayer(open) { if (!it && open) notice = "Плеер VK не развернулся" }
    }

    fun command(command: VkPlayerCommand, percent: Int = 0) {
        notice = null
        owner?.command(command, percent) {
            if (!it) notice = "Команда VK сейчас недоступна"
        }
    }

    fun changeCollection(track: MusicRow) {
        notice = null
        session?.changeCollection(source, snapshot?.query.orEmpty(), track) { success ->
            if (!success) notice = if (source == MusicSource.COLLECTION) "VK не подтвердил удаление трека"
            else "VK не подтвердил добавление трека"
        }
    }

    LaunchedEffect(session, loginInProgress, loginRequired) {
        if (!favoritesSelected && session?.status == null) select(source)
    }

    LaunchedEffect(session) {
        if (session == null) return@LaunchedEffect
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                owner?.refreshVisibleMusic()
                delay(800)
            }
        }
    }

    val matching = snapshot?.source == source && (source != MusicSource.SEARCH || snapshot.query == query)
    LaunchedEffect(source, query, matching, snapshot?.rows?.size) {
        if (matching && snapshot?.rows?.isNotEmpty() == true) loading = false
        else {
            delay(7_000)
            loading = false
        }
    }
    BackHandler(showPlayer || tab != "Музыка" || favoritesSelected || loginInProgress) {
        when {
            showPlayer -> fullPlayer(false)
            tab != "Музыка" -> tab = "Музыка"
            favoritesSelected -> select(source)
            loginInProgress -> session?.cancelLogin()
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
        pendingRemoval?.let { track ->
            AlertDialog(
                onDismissRequest = { pendingRemoval = null },
                title = { Text("Удалить из моей музыки?") },
                text = { Text(track.title) },
                confirmButton = {
                    TextButton(onClick = {
                        pendingRemoval = null
                        changeCollection(track)
                    }) { Text("Удалить") }
                },
                dismissButton = { TextButton(onClick = { pendingRemoval = null }) { Text("Отмена") } },
            )
        }
        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface).safeDrawingPadding()) {
            if (owner != null) key(owner, generation) {
                AndroidView(
                    factory = { FrameLayout(it).also(owner::attach) },
                    modifier = Modifier.fillMaxSize().padding(top = 56.dp),
                    update = { owner.session?.showWebContent(showLogin) },
                    onRelease = owner::detach,
                )
            }
            if (showLogin) {
                Surface(Modifier.fillMaxWidth()) {
                    Row(Modifier.height(56.dp).padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text("ВКонтакте", Modifier.weight(1f), style = MaterialTheme.typography.titleLarge)
                        TextButton(onClick = { session?.cancelLogin() }) { Text("К музыке") }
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
                                    OutlinedButton(enabled = session?.available == true &&
                                        !loginInProgress && !loginRequired && !signingOut, onClick = {
                                        if (session?.openSignOut() == true) {
                                            notice = null
                                            tab = "Музыка"
                                        }
                                    }) { Text("Выйти из аккаунта VK") }
                                    Text("Версия приложения ${BuildConfig.VERSION_NAME}",
                                        style = MaterialTheme.typography.bodyMedium)
                                    val release = availableRelease
                                    val progress = downloadProgress
                                    OutlinedButton(enabled = !checkingRelease && progress == null, onClick = {
                                        notice = null
                                        when {
                                            updateApkPath != null -> installUpdate()
                                            release != null -> {
                                                downloadProgress = -1
                                                scope.launch {
                                                    try {
                                                        val apk = downloadReleaseApk(
                                                            context, BuildConfig.RELEASE_REPOSITORY, release,
                                                        ) { downloadProgress = it }
                                                        updateApkPath = apk.path
                                                        lifecycle.withResumed { installUpdate() }
                                                    } catch (_: IOException) {
                                                        notice = "Не удалось скачать или проверить обновление"
                                                    } finally {
                                                        downloadProgress = null
                                                    }
                                                }
                                            }
                                            else -> {
                                                checkingRelease = true
                                                scope.launch {
                                                    notice = try {
                                                        val latest = readLatestRelease(BuildConfig.RELEASE_REPOSITORY)
                                                        if (latest.code > BuildConfig.VERSION_CODE) {
                                                            availableRelease = latest
                                                            null
                                                        } else "Обновлений нет"
                                                    } catch (_: IOException) {
                                                        "Не удалось проверить обновление"
                                                    } catch (_: JSONException) {
                                                        "Сведения о выпуске повреждены"
                                                    } finally {
                                                        checkingRelease = false
                                                    }
                                                }
                                            }
                                        }
                                    }) {
                                        Text(when {
                                            checkingRelease -> "Проверяем обновления…"
                                            progress == -1 -> "Скачиваем обновление…"
                                            progress != null -> "Скачиваем обновление… $progress%"
                                            updateApkPath != null -> "Установить обновление"
                                            release != null -> "Скачать обновление ${release.name}"
                                            else -> "Проверить обновление"
                                        })
                                    }
                                }
                                else -> Column {
                                    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp).selectableGroup()
                                        .clip(RoundedCornerShape(18.dp))
                                        .background(MaterialTheme.colorScheme.surfaceContainer).padding(4.dp)) {
                                        listOf(MusicSource.COLLECTION to "Моя музыка", MusicSource.CHART to "Чарт",
                                            null to "Избранное", MusicSource.SEARCH to "Поиск").forEach { (item, label) ->
                                            val selected = if (item == null) favoritesSelected
                                                else !favoritesSelected && source == item
                                            Box(Modifier.weight(1f).clip(RoundedCornerShape(14.dp))
                                                .background(if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent)
                                                .selectable(selected, role = Role.Tab, onClick = {
                                                    if (item == null) {
                                                        favoritesSelected = true
                                                        notice = null
                                                    } else select(item)
                                                })
                                                .heightIn(min = 48.dp).padding(horizontal = 5.dp, vertical = 9.dp),
                                                contentAlignment = Alignment.Center) {
                                                Text(label, style = MaterialTheme.typography.labelLarge,
                                                    color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer
                                                    else MaterialTheme.colorScheme.onSurfaceVariant)
                                            }
                                        }
                                    }
                                    if (!favoritesSelected && source == MusicSource.SEARCH) {
                                        fun search() {
                                            if (session?.trackActionPending == true) return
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
                                        favoritesSelected -> {
                                            val favorites = owner?.favorites.orEmpty()
                                            if (favorites.isEmpty()) Text("Сохранённых треков пока нет", Modifier.padding(20.dp))
                                            else savedStates.SaveableStateProvider("favorites") {
                                                LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
                                                    itemsIndexed(favorites, key = { _, track -> track.key }) { _, track ->
                                                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                                            .background(if (track == localTrack) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent)
                                                            .clickable(role = Role.Button) { owner?.playOffline(track) }
                                                            .heightIn(min = 60.dp).padding(horizontal = 10.dp),
                                                            verticalAlignment = Alignment.CenterVertically) {
                                                            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                                                                Text(track.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                                                Text(track.artist, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                                                    style = MaterialTheme.typography.bodySmall)
                                                            }
                                                            IconButton(onClick = { owner?.removeOffline(track) }) {
                                                                Icon(Icons.Default.Delete, "Удалить сохранённый трек")
                                                            }
                                                        }
                                                    }
                                                }
                                            }
                                        }
                                        session == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                        signingOut -> Column(Modifier.padding(20.dp)) {
                                            LinearProgressIndicator(Modifier.fillMaxWidth())
                                            Text("Выходим из аккаунта VK", Modifier.padding(top = 12.dp))
                                        }
                                        loginInProgress -> Column(Modifier.padding(20.dp)) {
                                            LinearProgressIndicator(Modifier.fillMaxWidth())
                                            TextButton(onClick = session::cancelLogin) { Text("Отмена") }
                                        }
                                        session.status != null -> Column(Modifier.padding(20.dp)) {
                                            Text(session.status.orEmpty())
                                            if (loginRequired && session.available) {
                                                OutlinedButton(onClick = ::openLogin) { Text("Повторить вход") }
                                            } else {
                                                OutlinedButton(onClick = {
                                                    owner?.discardSession()
                                                    generation++
                                                }) { Text("Открыть заново") }
                                            }
                                        }
                                        loginRequired -> Column(Modifier.padding(20.dp)) {
                                            TextButton(onClick = ::openLogin) { Text("Войти в VK") }
                                        }
                                        !session.bridgeAvailable -> Text("Обновите Android System WebView.", Modifier.padding(20.dp))
                                        source == MusicSource.SEARCH && query.isBlank() -> Unit
                                        matching && snapshot.rows.isNotEmpty() -> savedStates.SaveableStateProvider(source.name) {
                                            MusicList(
                                                source, snapshot.rows, query, player, session.trackActionPending,
                                                loadMore = { session.loadMore(source) },
                                                inspectSearchRows = session::inspectSearchRows,
                                                changeCollection = { track ->
                                                    if (source == MusicSource.COLLECTION) pendingRemoval = track
                                                    else changeCollection(track)
                                                },
                                                savedKeys = owner?.favorites.orEmpty().mapTo(mutableSetOf()) { it.key },
                                                savingKey = owner?.saving,
                                                saveOffline = { track -> owner?.saveTrack(source, track) },
                                                play = { track ->
                                                    notice = null
                                                    owner?.playOnline(source, snapshot.query, track) {
                                                        if (!it) notice = "Трек сейчас недоступен в VK"
                                                    }
                                                },
                                            )
                                        }
                                        loading -> LinearProgressIndicator(Modifier.fillMaxWidth())
                                        else -> Column(Modifier.padding(20.dp)) {
                                            Text(if (source == MusicSource.SEARCH && matching) "Ничего не найдено."
                                            else if (matching) "В списке пока нет треков."
                                            else "Не удалось получить список VK. Проверьте вход в аккаунт.")
                                            TextButton(onClick = { select(source) }) { Text("Повторить") }
                                            if (!matching || source == MusicSource.COLLECTION) {
                                                TextButton(onClick = ::openLogin) { Text("Войти в VK") }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        if (owner?.saving != null) LinearProgressIndicator(Modifier.fillMaxWidth())
                        (notice ?: owner?.offlineNotice ?: offline?.error)?.let { Text(it, Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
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
                PlayerPanel(player, localTrack?.cover, ::command) { repeat ->
                    if (localTrack != null) offline?.mode(repeat)
                    else session?.changeMode(repeat) { if (!it) notice = "Режим VK недоступен" }
                }
            }
        }
    }
}

@Composable
private fun MusicList(source: MusicSource, rows: List<MusicRow>, query: String, player: OnlinePlayer?,
                      actionPending: Boolean, loadMore: () -> Unit, inspectSearchRows: (Int) -> Unit,
                      changeCollection: (MusicRow) -> Unit, savedKeys: Set<String>, savingKey: String?,
                      saveOffline: (MusicRow) -> Unit, play: (MusicRow) -> Unit) {
    var count by rememberSaveable(source, query) { mutableIntStateOf(25) }
    LaunchedEffect(source, query, count) {
        if (source == MusicSource.SEARCH) inspectSearchRows(count)
    }
    LazyColumn(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) {
        itemsIndexed(rows.take(count), key = { _, row -> "${row.index}-${row.key}" }) { index, row ->
            val current = player?.title == row.title && player.artist == row.artist
            Row(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                    .background(if (current) MaterialTheme.colorScheme.surfaceContainer else Color.Transparent)
                    .clickable(enabled = !actionPending, role = Role.Button) { play(row) }.heightIn(min = 60.dp)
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
                if (source != MusicSource.SEARCH) {
                    val saved = row.key in savedKeys
                    IconButton(onClick = { saveOffline(row) }, enabled = !saved && savingKey == null && !actionPending) {
                        when {
                            saved -> Icon(Icons.Default.Check, "Сохранено офлайн")
                            savingKey == row.key -> CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                            else -> Icon(Icons.Default.KeyboardArrowDown, "Сохранить для офлайна")
                        }
                    }
                }
                val removing = source == MusicSource.COLLECTION
                IconButton(
                    onClick = { changeCollection(row) },
                    enabled = !actionPending && row.saved != true,
                ) {
                    when {
                        removing -> Icon(Icons.Default.Delete, "Удалить из моей музыки")
                        row.saved == true -> Icon(Icons.Default.Check, "В моей музыке")
                        else -> Icon(Icons.Default.Add, "Добавить в мою музыку")
                    }
                }
            }
        }
        if (count < rows.size || source == MusicSource.COLLECTION || source == MusicSource.CHART && rows.size < 100) {
            item {
                TextButton(enabled = !actionPending, onClick = {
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
private fun PlayerPanel(player: OnlinePlayer?, cover: File?, command: (VkPlayerCommand, Int) -> Unit, mode: (Boolean) -> Unit) {
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (player == null) {
            Text("Плеер VK пока недоступен")
            return@Column
        }
        AlbumArt(player.cover, Modifier.align(Alignment.CenterHorizontally)
            .widthIn(max = 340.dp).fillMaxWidth().aspectRatio(1f), cover)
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
private fun AlbumArt(url: String?, modifier: Modifier, local: File? = null) {
    val bitmap by produceState<android.graphics.Bitmap?>(null, url, local) {
        value = loadTrackArtwork(url, local)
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
