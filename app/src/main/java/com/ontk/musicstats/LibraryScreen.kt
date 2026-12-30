package com.ontk.musicstats

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

private enum class MenuAction(val label: String) {
    NEXT("Играть следом"),
    QUEUE("В очередь"),
    PLAYLIST("В плейлист…"),
    FAVORITE("В любимое"),
    REMOVE("Убрать из плейлиста")
}

private val TRACK_ACTIONS = listOf(MenuAction.NEXT, MenuAction.QUEUE, MenuAction.PLAYLIST, MenuAction.FAVORITE)
private val SORT_LABELS = listOf("По названию", "По исполнителю", "По популярности", "Недавно добавленные")
private val SORTS = listOf(LibrarySort.TITLE, LibrarySort.ARTIST, LibrarySort.POPULAR, LibrarySort.ADDED)

@Composable
private fun MoreButton(onClick: () -> Unit) {
    val color = MaterialTheme.colorScheme.onSurfaceVariant
    Box(
        modifier = Modifier.size(40.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.size(18.dp)) {
            val x = this.size.width / 2f
            for (f in listOf(0.18f, 0.5f, 0.82f)) {
                drawCircle(color, radius = 2.2.dp.toPx(), center = Offset(x, this.size.height * f))
            }
        }
    }
}

@Composable
private fun RowMenu(actions: List<MenuAction>, onAction: (MenuAction) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        MoreButton { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            actions.forEach { a ->
                DropdownMenuItem(text = { Text(a.label) }, onClick = {
                    open = false
                    onAction(a)
                })
            }
        }
    }
}

@Composable
private fun NavChip(ico: Ico?, label: String, selected: Boolean, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(50)
    Row(
        modifier = Modifier
            .clip(shape)
            .background(if (selected) cs.primary else Color.Transparent)
            .border(1.dp, if (selected) cs.primary else cs.outline, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (ico != null) {
            Icon24(ico, if (selected) cs.onPrimary else cs.onSurface, size = 18.dp)
            Spacer(modifier = Modifier.width(8.dp))
        }
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.SemiBold,
            color = if (selected) cs.onPrimary else cs.onSurface,
            maxLines = 1
        )
    }
}

@Composable
private fun SectionHeader(title: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            title,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Black,
            modifier = Modifier.weight(1f)
        )
        if (action != null) {
            Text(
                "$action  ›",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.clip(RoundedCornerShape(8.dp)).clickable(onClick = onAction).padding(6.dp)
            )
        }
    }
}

@Composable
private fun SortMenu(selected: Int, onSelect: (Int) -> Unit) {
    val cs = MaterialTheme.colorScheme
    var open by remember { mutableStateOf(false) }
    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .border(1.dp, cs.outline, RoundedCornerShape(50))
                .clickable { open = true }
                .padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(SORT_LABELS[selected], style = MaterialTheme.typography.labelMedium, color = cs.onSurfaceVariant)
            Spacer(modifier = Modifier.width(4.dp))
            Icon24(Ico.CHEVRON_DOWN, cs.onSurfaceVariant, size = 16.dp)
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            SORT_LABELS.forEachIndexed { i, label ->
                DropdownMenuItem(text = { Text(label) }, onClick = {
                    open = false
                    onSelect(i)
                })
            }
        }
    }
}

@Composable
private fun TrackRow(
    track: LibraryTrack,
    actions: List<MenuAction>,
    onClick: () -> Unit,
    onAction: (MenuAction) -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val playing = track.uri == PlayerController.currentUri
    Row(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(modifier = Modifier.width(22.dp), contentAlignment = Alignment.CenterStart) {
            if (playing) Icon24(Ico.BARS, cs.primary, size = 18.dp)
        }
        CoverThumb(track.uri, track.title, 52.dp)
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                track.title,
                fontWeight = if (playing) FontWeight.Black else FontWeight.SemiBold,
                color = if (playing) cs.primary else cs.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                track.artists,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (track.plays > 0) {
            Text(
                "×${track.plays}",
                fontFamily = FontFamily.Monospace,
                style = MaterialTheme.typography.labelSmall,
                color = cs.primary
            )
            Spacer(modifier = Modifier.width(4.dp))
        }
        RowMenu(actions, onAction)
    }
}

@Composable
private fun TrackTile(track: LibraryTrack, onClick: () -> Unit) {
    val cs = MaterialTheme.colorScheme
    Column(modifier = Modifier.width(116.dp).clip(RoundedCornerShape(12.dp)).clickable(onClick = onClick)) {
        CoverThumb(track.uri, track.title, 116.dp)
        Spacer(modifier = Modifier.height(6.dp))
        Text(track.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(
            track.artists,
            style = MaterialTheme.typography.bodySmall,
            color = cs.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun CollectionTile(
    title: String,
    subtitle: String,
    size: Dp = 104.dp,
    brush: Brush? = null,
    outlined: Boolean = false,
    onClick: () -> Unit,
    inner: @Composable () -> Unit
) {
    val cs = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(16.dp)
    Column(modifier = Modifier.width(size).clip(shape).clickable(onClick = onClick)) {
        Box(
            modifier = Modifier
                .size(size)
                .clip(shape)
                .then(
                    if (brush != null) Modifier.background(brush)
                    else Modifier.background(cs.surfaceVariant)
                )
                .then(if (outlined) Modifier.border(1.dp, cs.outline, shape) else Modifier),
            contentAlignment = Alignment.Center
        ) { inner() }
        Spacer(modifier = Modifier.height(6.dp))
        Text(title, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (subtitle.isNotEmpty()) {
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = cs.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

@Composable
private fun Modifier.horizontalScrollRow(): Modifier = this.horizontalScroll(rememberScrollState())

private fun needsNotificationPermission(context: Context): Boolean =
    Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED

private fun toast(context: Context, text: String) =
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()

@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val cs = MaterialTheme.colorScheme
    val db = remember { StatsDb.get(context) }
    val version = NowPlaying.version
    var tick by remember { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    // 0 все, 1 избранное, 2 плейлисты, 3 недавние, 4 исполнители, 5 альбомы
    var tab by rememberSaveable { mutableIntStateOf(0) }
    var sortIdx by rememberSaveable { mutableIntStateOf(2) }
    var filterArtist by rememberSaveable { mutableStateOf<String?>(null) }
    var filterAlbum by rememberSaveable { mutableStateOf<String?>(null) }
    var filterPlayed by rememberSaveable { mutableStateOf(false) }
    var filterLabel by rememberSaveable { mutableStateOf("") }
    var openPlaylist by rememberSaveable { mutableStateOf<Long?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var sourcesOpen by remember { mutableStateOf(false) }
    var addTarget by remember { mutableStateOf<LibraryTrack?>(null) }
    var newPlaylistDialog by remember { mutableStateOf(false) }
    var newPlaylistTrack by remember { mutableStateOf<LibraryTrack?>(null) }
    var newPlaylistName by remember { mutableStateOf("") }

    val filtering = query.isNotBlank() || filterArtist != null || filterAlbum != null || filterPlayed
    val count = remember(version, tick) { db.libraryCount() }
    val totals = remember(version, tick) { db.libraryTotals() }
    val tracks = remember(version, tick, query, sortIdx, tab, filterArtist, filterAlbum, filterPlayed) {
        if (tab == 0) db.libraryTracks(query, SORTS[sortIdx], 1000, filterArtist, filterAlbum, filterPlayed)
        else emptyList()
    }
    val recent = remember(version, tick, tab) {
        if (tab == 0 || tab == 3) db.recentLibraryTracks(if (tab == 3) 100 else 12) else emptyList()
    }
    val lists = remember(version, tick, tab) { if (tab == 0 || tab == 2) db.playlists() else emptyList() }
    val favs = remember(version, tick, tab) { if (tab == 0 || tab == 1) db.favorites() else emptyList() }
    val artists = remember(version, tick, tab) { if (tab == 4) db.libraryArtists() else emptyList() }
    val albums = remember(version, tick, tab) { if (tab == 5) db.libraryAlbums() else emptyList() }
    val listTracks = remember(version, tick, openPlaylist) {
        openPlaylist?.let { db.userPlaylistTracks(it) } ?: emptyList()
    }
    val suggestion = remember(version, Suggestions.tick, AppSettings.suggestionsEnabled, AppSettings.suggestMinPlays, tab) {
        if (tab == 0 && AppSettings.suggestionsEnabled) {
            Suggestions.compute(db, AppSettings.suggestMinPlays, context.packageName)
        } else null
    }

    LaunchedEffect(Unit) { PlayerController.connect(context) }

    val notificationLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { }
    val audioLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) LibraryScanner.scan(context) else message = "Без доступа к файлам нельзя найти музыку на телефоне."
    }
    val treeLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            try {
                context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                AppSettings.addLibraryTree(context, uri.toString())
                LibraryScanner.scan(context)
            } catch (e: SecurityException) {
                message = "Не удалось получить доступ к папке."
            }
        }
    }

    fun play(list: List<LibraryTrack>, index: Int) {
        if (needsNotificationPermission(context)) notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        PlayerController.playQueue(context, list, index)
    }

    fun scanDevice() {
        if (LibraryScanner.hasPermission(context)) LibraryScanner.scan(context)
        else audioLauncher.launch(LibraryScanner.audioPermission())
    }

    fun clearFilters() {
        filterArtist = null
        filterAlbum = null
        filterPlayed = false
        query = ""
    }

    fun handle(track: LibraryTrack, action: MenuAction) {
        when (action) {
            MenuAction.NEXT -> {
                PlayerController.playNext(context, track)
                toast(context, "Сыграет следом")
            }
            MenuAction.QUEUE -> {
                PlayerController.enqueue(context, track)
                toast(context, "Добавлено в очередь")
            }
            MenuAction.PLAYLIST -> addTarget = track
            MenuAction.FAVORITE -> {
                db.addFavorite(track.trackKey, track.artists, track.title, context.packageName)
                toast(context, "В любимом")
                tick++
            }
            MenuAction.REMOVE -> {
                openPlaylist?.let { db.removeFromPlaylist(it, track.trackKey) }
                tick++
            }
        }
    }

    // ---- диалоги ----

    addTarget?.let { target ->
        val all = db.playlists()
        AlertDialog(
            onDismissRequest = { addTarget = null },
            title = { Text("В плейлист") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    all.forEach { p ->
                        TextButton(onClick = {
                            db.addToPlaylist(p.id, target)
                            addTarget = null
                            tick++
                            toast(context, "Добавлено в «${p.name}»")
                        }) { Text("${p.name} (${p.count})") }
                    }
                    TextButton(onClick = {
                        newPlaylistTrack = target
                        addTarget = null
                        newPlaylistDialog = true
                    }) { Text("+ Новый плейлист") }
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = { addTarget = null }) { Text("Отмена") } }
        )
    }

    if (newPlaylistDialog) {
        AlertDialog(
            onDismissRequest = { newPlaylistDialog = false },
            title = { Text("Новый плейлист") },
            text = {
                OutlinedTextField(
                    value = newPlaylistName,
                    onValueChange = { newPlaylistName = it.take(40) },
                    label = { Text("Название") },
                    singleLine = true
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    val name = newPlaylistName.trim()
                    if (name.isNotEmpty()) {
                        val id = db.createPlaylist(name)
                        newPlaylistTrack?.let { db.addToPlaylist(id, it) }
                        tick++
                    }
                    newPlaylistDialog = false
                    newPlaylistName = ""
                    newPlaylistTrack = null
                }) { Text("Создать") }
            },
            dismissButton = { TextButton(onClick = { newPlaylistDialog = false }) { Text("Отмена") } }
        )
    }

    if (sourcesOpen) {
        AlertDialog(
            onDismissRequest = { sourcesOpen = false },
            title = { Text("Источники музыки") },
            text = {
                Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = { scanDevice() }, shape = PillShape, enabled = !LibraryScanner.scanning) {
                            Text("Обновить")
                        }
                        OutlinedButton(onClick = { treeLauncher.launch(null) }, shape = PillShape) {
                            Text("Добавить папку")
                        }
                    }
                    if (LibraryScanner.scanning) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text("Сканирую… найдено ${LibraryScanner.found}", style = MaterialTheme.typography.bodySmall)
                    }
                    (LibraryScanner.message ?: message)?.let {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(it, style = MaterialTheme.typography.bodySmall)
                    }
                    AppSettings.libraryTrees.forEach { tree ->
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                Uri.parse(tree).lastPathSegment.orEmpty(),
                                modifier = Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            TextButton(onClick = {
                                db.removeLibrarySource("tree:$tree")
                                AppSettings.removeLibraryTree(context, tree)
                                tick++
                            }) { Text("Убрать") }
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Файлы из облака читаются по мере воспроизведения, поэтому первое сканирование " +
                                "большой облачной папки может быть долгим.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                }
            },
            confirmButton = { TextButton(onClick = { sourcesOpen = false }) { Text("Готово") } }
        )
    }

    // ---- экран ----

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "Музыка",
                        style = MaterialTheme.typography.displaySmall,
                        fontWeight = FontWeight.Black
                    )
                    if (count > 0) MonoLabel("$count треков · ${formatDuration(totals.second)}")
                }
                IconBtn(Ico.REFRESH) { scanDevice() }
                IconBtn(Ico.FOLDER) { sourcesOpen = true }
            }
        }

        if (count == 0 && !LibraryScanner.scanning) {
            item {
                Panel {
                    MonoLabel("своя музыка")
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "Здесь играют твои файлы",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Black
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        "Добавь музыку с телефона или папку (в том числе из облака, например " +
                                "Google Диска). Slukh ничего не копирует: он проигрывает файлы, " +
                                "а прослушивания попадают в статистику.",
                        style = MaterialTheme.typography.bodySmall,
                        color = cs.onSurfaceVariant
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { scanDevice() }, shape = PillShape) { Text("Музыка на телефоне") }
                        OutlinedButton(onClick = { treeLauncher.launch(null) }, shape = PillShape) { Text("Папка") }
                    }
                    if (LibraryScanner.scanning || LibraryScanner.message != null || message != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        Text(
                            if (LibraryScanner.scanning) "Сканирую… найдено ${LibraryScanner.found}"
                            else (LibraryScanner.message ?: message).orEmpty(),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        } else {
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = {
                        query = it
                        if (it.isNotBlank() && tab != 0) tab = 0
                    },
                    placeholder = { Text("Поиск музыки") },
                    leadingIcon = { Icon24(Ico.SEARCH, cs.onSurfaceVariant, size = 20.dp) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            item {
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScrollRow(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    NavChip(Ico.BARS, "Все", tab == 0) { tab = 0; openPlaylist = null; clearFilters() }
                    NavChip(Ico.HEART, "Избранное", tab == 1) { tab = 1; openPlaylist = null }
                    NavChip(Ico.QUEUE, "Плейлисты", tab == 2) { tab = 2; openPlaylist = null }
                    NavChip(Ico.CLOCK, "Недавние", tab == 3) { tab = 3; openPlaylist = null }
                    NavChip(null, "Исполнители", tab == 4) { tab = 4; openPlaylist = null }
                    NavChip(null, "Альбомы", tab == 5) { tab = 5; openPlaylist = null }
                }
            }

            when (tab) {
                0 -> {
                    if (suggestion != null && !filtering) {
                        item { SuggestionCard(suggestion) }
                    }
                    if (!filtering) {
                        if (recent.isNotEmpty()) {
                            item {
                                Panel {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon24(Ico.CLOCK, cs.onSurface, size = 22.dp)
                                        Spacer(modifier = Modifier.width(10.dp))
                                        Text(
                                            "Недавно прослушанные",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Black,
                                            modifier = Modifier.weight(1f)
                                        )
                                        Text(
                                            "Все  ›",
                                            color = cs.onSurfaceVariant,
                                            modifier = Modifier.clip(RoundedCornerShape(8.dp))
                                                .clickable { tab = 3 }.padding(6.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.height(12.dp))
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        itemsIndexed(recent) { i, t -> TrackTile(t) { play(recent, i) } }
                                    }
                                }
                            }
                        }
                        item { SectionHeader("Плейлисты", "Все") { tab = 2 } }
                        item {
                            LazyRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                item {
                                    CollectionTile(
                                        "Избранное", "${favs.size} треков",
                                        brush = Brush.linearGradient(listOf(cs.primary, cs.primary.copy(alpha = 0.55f))),
                                        onClick = { tab = 1 }
                                    ) { Icon24(Ico.HEART, cs.onPrimary, size = 44.dp) }
                                }
                                item {
                                    CollectionTile("Часто слушаю", "по статистике", onClick = {
                                        filterPlayed = true
                                        filterLabel = "Часто слушаю"
                                        sortIdx = 2
                                    }) { Icon24(Ico.SPARK, cs.primary, size = 44.dp) }
                                }
                                itemsIndexed(lists) { _, p ->
                                    CollectionTile(p.name, "${p.count} треков", onClick = {
                                        tab = 2
                                        openPlaylist = p.id
                                    }) {
                                        Text(
                                            p.name.firstOrNull()?.uppercase().orEmpty(),
                                            color = cs.primary,
                                            fontWeight = FontWeight.Black,
                                            style = MaterialTheme.typography.displaySmall
                                        )
                                    }
                                }
                                item {
                                    CollectionTile("Создать плейлист", "", outlined = true, onClick = {
                                        newPlaylistTrack = null
                                        newPlaylistDialog = true
                                    }) { Icon24(Ico.PLUS, cs.onSurfaceVariant, size = 36.dp) }
                                }
                            }
                        }
                    } else if (filterArtist != null || filterAlbum != null || filterPlayed) {
                        item {
                            TextButton(onClick = { clearFilters() }) { Text("← $filterLabel · показать все") }
                        }
                    }

                    item {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                if (filtering) "Найдено" else "Все треки",
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.Black,
                                modifier = Modifier.weight(1f)
                            )
                            SortMenu(sortIdx) { sortIdx = it }
                        }
                    }
                    if (tracks.isNotEmpty()) {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                Button(onClick = { play(tracks, 0) }, shape = PillShape) { Text("Играть") }
                                OutlinedButton(onClick = { play(tracks.shuffled(), 0) }, shape = PillShape) {
                                    Text("Перемешать")
                                }
                                Text("${tracks.size}", fontFamily = FontFamily.Monospace, color = cs.onSurfaceVariant)
                            }
                        }
                    }
                    itemsIndexed(tracks) { index, track ->
                        TrackRow(track, TRACK_ACTIONS, { play(tracks, index) }) { handle(track, it) }
                    }
                }

                1 -> {
                    if (favs.isEmpty()) {
                        item {
                            Text(
                                "Пока пусто. Нажми сердце в плеере или выбери «В любимое» в меню у трека.",
                                color = cs.onSurfaceVariant
                            )
                        }
                    }
                    itemsIndexed(favs) { _, fav ->
                        val local = remember(fav.trackKey, version) { db.findLocal(fav.artists, fav.title) }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    if (local != null) play(listOf(local), 0)
                                    else toast(context, "Файла в библиотеке нет")
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverThumb(local?.uri.orEmpty(), fav.title, 52.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(fav.title, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    fav.artists + if (local != null) "" else " · нет файла",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            TextButton(onClick = {
                                db.removeFavorite(fav.trackKey)
                                tick++
                            }) { Text("Убрать") }
                        }
                    }
                }

                2 -> {
                    val openId = openPlaylist
                    if (openId == null) {
                        item {
                            OutlinedButton(onClick = {
                                newPlaylistTrack = null
                                newPlaylistDialog = true
                            }, shape = PillShape) { Text("Новый плейлист") }
                        }
                        if (lists.isEmpty()) {
                            item {
                                Text(
                                    "Плейлистов пока нет. Создай свой или добавь трек через меню у строки.",
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                        itemsIndexed(lists) { _, p ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { openPlaylist = p.id }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                CoverThumb("", p.name, 52.dp)
                                Spacer(modifier = Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(p.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        "${p.count} треков",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = cs.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    } else {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                TextButton(onClick = { openPlaylist = null }) { Text("← плейлисты") }
                                Spacer(modifier = Modifier.weight(1f))
                                TextButton(onClick = {
                                    db.deletePlaylist(openId)
                                    openPlaylist = null
                                    tick++
                                }) { Text("Удалить плейлист", color = cs.error) }
                            }
                        }
                        if (listTracks.isNotEmpty()) {
                            item {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { play(listTracks, 0) }, shape = PillShape) { Text("Играть") }
                                    OutlinedButton(onClick = { play(listTracks.shuffled(), 0) }, shape = PillShape) {
                                        Text("Перемешать")
                                    }
                                }
                            }
                        } else {
                            item { Text("В плейлисте пока пусто.", color = cs.onSurfaceVariant) }
                        }
                        itemsIndexed(listTracks) { index, track ->
                            TrackRow(
                                track,
                                listOf(MenuAction.NEXT, MenuAction.QUEUE, MenuAction.REMOVE),
                                { play(listTracks, index) }
                            ) { handle(track, it) }
                        }
                    }
                }

                3 -> {
                    if (recent.isEmpty()) {
                        item {
                            Text(
                                "Здесь появятся треки из библиотеки, которые ты недавно слушал в любом плеере.",
                                color = cs.onSurfaceVariant
                            )
                        }
                    } else {
                        item {
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                Button(onClick = { play(recent, 0) }, shape = PillShape) { Text("Играть") }
                            }
                        }
                    }
                    itemsIndexed(recent) { index, track ->
                        TrackRow(track, TRACK_ACTIONS, { play(recent, index) }) { handle(track, it) }
                    }
                }

                4 -> {
                    itemsIndexed(artists) { _, a ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    filterArtist = a.key
                                    filterAlbum = null
                                    filterPlayed = false
                                    filterLabel = a.name
                                    tab = 0
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            ArtistMark(a.name)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(a.name, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${a.count} треков",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                else -> {
                    itemsIndexed(albums) { _, al ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable {
                                    filterAlbum = al.album
                                    filterArtist = null
                                    filterPlayed = false
                                    filterLabel = al.album
                                    tab = 0
                                }
                                .padding(vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            CoverThumb("", al.album, 52.dp)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(al.album, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(
                                    "${al.artists.substringBefore(',')} · ${al.count} треков",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = cs.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }
                }
            }
        }
        item { Spacer(modifier = Modifier.height(8.dp)) }
    }
}