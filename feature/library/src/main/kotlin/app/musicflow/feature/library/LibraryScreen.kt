package app.musicflow.feature.library

import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import app.musicflow.core.designsystem.component.glass
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.OutlinedTextField
import androidx.compose.runtime.remember
import androidx.activity.compose.BackHandler
import app.musicflow.core.common.TextMatching
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.TrendingUp
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicflow.core.designsystem.component.Artwork
import app.musicflow.core.designsystem.component.PillChip
import app.musicflow.core.designsystem.component.MessageState
import app.musicflow.core.designsystem.component.TrackRow
import app.musicflow.core.designsystem.navigation.LibrarySection
import app.musicflow.core.designsystem.navigation.LocalNavigator
import app.musicflow.core.designsystem.navigation.LocalTrackMenu

private enum class LibTab { PLAYLISTS, SONGS, ALBUMS, ARTISTS }

@Composable
fun LibraryScreen(contentPadding: PaddingValues, vm: LibraryViewModel = hiltViewModel()) {
    val nav = LocalNavigator.current
    val menu = LocalTrackMenu.current
    val allPlaylists by vm.playlists.collectAsStateWithLifecycle()
    val allFavorites by vm.favorites.collectAsStateWithLifecycle()
    val allAlbums by vm.albums.collectAsStateWithLifecycle()
    val allArtists by vm.artists.collectAsStateWithLifecycle()
    var searching by rememberSaveable { mutableStateOf(false) }
    var query by rememberSaveable { mutableStateOf("") }
    val matches = remember(query) { TextMatching.libraryFilter(query) }
    val filtering = query.isNotBlank()
    val playlists = remember(allPlaylists, query) {
        if (filtering) allPlaylists.filter { matches(it.name) } else allPlaylists
    }
    val favorites = remember(allFavorites, query) {
        if (filtering) allFavorites.filter { matches("${it.title} ${it.artistLine} ${it.album?.title.orEmpty()}") } else allFavorites
    }
    val albums = remember(allAlbums, query) {
        if (filtering) allAlbums.filter { matches("${it.title} ${it.artistLine}") } else allAlbums
    }
    val artists = remember(allArtists, query) {
        if (filtering) allArtists.filter { matches(it.name) } else allArtists
    }
    fun closeSearch() {
        searching = false
        query = ""
    }
    BackHandler(searching) { closeSearch() }
    val busy by vm.busy.collectAsStateWithLifecycle()
    var tab by rememberSaveable { mutableStateOf(LibTab.PLAYLISTS) }
    var showCreate by rememberSaveable { mutableStateOf(false) }
    var showImportUrl by rememberSaveable { mutableStateOf(false) }
    var addMenu by rememberSaveable { mutableStateOf(false) }
    val pickM3u = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let(vm::importM3u) }

    LibraryEventsEffect(vm.events, onOpenPlaylist = nav::openUserPlaylist)

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    app.musicflow.core.designsystem.navigation.ScrollToTopOnReselect(listState)
    LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
        item {
            Row(Modifier.windowInsetsPadding(WindowInsets.statusBars).padding(start = 20.dp, end = 8.dp, top = 20.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.lib_title), style = MaterialTheme.typography.headlineMedium, modifier = Modifier.weight(1f))
                app.musicflow.core.designsystem.component.GlassIconButton(
                    if (searching) Icons.Rounded.Close else Icons.Rounded.Search,
                    stringResource(if (searching) R.string.lib_close_search else R.string.lib_library_search),
                    { if (searching) closeSearch() else searching = true },
                )
                Spacer(Modifier.width(10.dp))
                app.musicflow.core.designsystem.component.GlassIconButton(Icons.Rounded.Settings, stringResource(R.string.lib_settings), nav::openSettings)
                Spacer(Modifier.width(10.dp))
                Box {
                    app.musicflow.core.designsystem.component.GlassIconButton(Icons.Rounded.Add, stringResource(R.string.lib_add), { addMenu = true })
                    DropdownMenu(expanded = addMenu, onDismissRequest = { addMenu = false }) {
                        DropdownMenuItem(text = { Text(stringResource(R.string.lib_new_playlist)) }, leadingIcon = { Icon(Icons.AutoMirrored.Rounded.PlaylistAdd, null) }, onClick = { addMenu = false; showCreate = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.lib_import_url)) }, leadingIcon = { Icon(Icons.Rounded.Link, null) }, onClick = { addMenu = false; showImportUrl = true })
                        DropdownMenuItem(text = { Text(stringResource(R.string.lib_import_m3u)) }, leadingIcon = { Icon(Icons.Rounded.Add, null) }, onClick = { addMenu = false; pickM3u.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "application/x-mpegurl", "text/plain", "*/*")) })
                    }
                }
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 16.dp))
        }
        if (searching) item(key = "filter") {
            OutlinedTextField(
                value = query, onValueChange = { query = it }, singleLine = true,
                label = { Text(stringResource(R.string.lib_library_search)) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                trailingIcon = {
                    if (query.isNotEmpty()) IconButton(onClick = { query = "" }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.lib_clear_query))
                    }
                },
            )
        }
        if (!searching) item {
            // Compact cards, two per row: a square icon tile (the accent for Liked songs) and the name.
            Column(Modifier.padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Shortcut(Icons.Rounded.Favorite, stringResource(R.string.lib_favorites), trackCount(favorites.size), Modifier.weight(1f), highlight = true) { nav.openLibrarySection(LibrarySection.FAVORITES) }
                    Shortcut(Icons.Rounded.Schedule, stringResource(R.string.lib_recent), null, Modifier.weight(1f)) { nav.openLibrarySection(LibrarySection.RECENT) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Shortcut(Icons.Rounded.TrendingUp, stringResource(R.string.lib_most_played), null, Modifier.weight(1f)) { nav.openLibrarySection(LibrarySection.MOST_PLAYED) }
                    Shortcut(Icons.Rounded.History, stringResource(R.string.lib_history), null, Modifier.weight(1f)) { nav.openLibrarySection(LibrarySection.HISTORY) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Shortcut(Icons.Rounded.DownloadDone, stringResource(R.string.lib_downloads), null, Modifier.weight(1f)) { nav.openLibrarySection(LibrarySection.DOWNLOADS) }
                    Shortcut(Icons.Rounded.PhoneAndroid, stringResource(R.string.lib_local), null, Modifier.weight(1f)) { nav.openLibrarySection(LibrarySection.LOCAL) }
                }
            }
        }
        if (!filtering) item {
            app.musicflow.core.designsystem.component.ChipRow(
                LibTab.entries.map { stringResource(it.label()) },
                LibTab.entries.indexOf(tab), { tab = LibTab.entries[it] },
                Modifier.padding(top = 4.dp, bottom = 8.dp),
            )
        }
        val groups = mapOf(
            LibTab.PLAYLISTS to playlists.size, LibTab.SONGS to favorites.size,
            LibTab.ALBUMS to albums.size, LibTab.ARTISTS to artists.size,
        )
        if (filtering && groups.values.all { it == 0 }) item { MessageState(stringResource(R.string.lib_no_library_match)) }
        for ((section, count) in groups) {
            if (filtering && count == 0 || !filtering && tab != section) continue
            if (filtering) item(key = section.name) {
                Text("${stringResource(section.label())} · $count", Modifier.padding(16.dp),
                    color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.titleSmall)
            }
            when (section) {
                LibTab.PLAYLISTS -> if (playlists.isEmpty()) item {
                    MessageState(stringResource(R.string.lib_no_playlists), body = stringResource(R.string.lib_no_playlists_body),
                        actionLabel = stringResource(R.string.lib_new_playlist), onAction = { showCreate = true })
                } else items(playlists, key = { "p${it.id}" }) { p ->
                    EntityRow(p.name, trackCount(p.trackCount), p.artworkUrl) { nav.openUserPlaylist(p.id) }
                }
                LibTab.SONGS -> if (favorites.isEmpty()) item { MessageState(stringResource(R.string.lib_no_favorites)) }
                else items(favorites, key = { "f${it.id.value}" }) { t ->
                    TrackRow(t, onClick = { vm.playFavoritesFrom(t, favorites) }, onMore = { menu.open(t) })
                }
                LibTab.ALBUMS -> if (albums.isEmpty()) item { MessageState(stringResource(R.string.lib_no_albums)) }
                else items(albums, key = { "a${it.id.value}" }) { a ->
                    EntityRow(a.title, a.artistLine, a.artworkUrl) { nav.openCollection(a.id) }
                }
                LibTab.ARTISTS -> if (artists.isEmpty()) item { MessageState(stringResource(R.string.lib_no_artists)) }
                else items(artists, key = { "r${it.id.value}" }) { a ->
                    EntityRow(a.name, null, a.artworkUrl, circle = true) { nav.openArtist(a.id) }
                }
            }
        }
    }

    if (showCreate) TextInputDialog(stringResource(R.string.lib_new_playlist), confirm = stringResource(R.string.lib_create), label = stringResource(R.string.lib_name), onDismiss = { showCreate = false }, onConfirm = vm::create)
    if (showImportUrl) TextInputDialog(stringResource(R.string.lib_import_url), confirm = stringResource(R.string.lib_import), label = stringResource(R.string.lib_playlist_link), onDismiss = { showImportUrl = false }, onConfirm = vm::importUrl)
}

@Composable
private fun Shortcut(icon: ImageVector, title: String, subtitle: String?, modifier: Modifier = Modifier, highlight: Boolean = false, onClick: () -> Unit) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(12.dp)
    val accent = app.musicflow.core.designsystem.theme.LocalAccent.current
    Row(
        modifier.height(64.dp).clip(shape).background(MaterialTheme.colorScheme.surfaceContainer).clickable(onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(64.dp).background(if (highlight) accent else MaterialTheme.colorScheme.surfaceContainerHighest),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, Modifier.size(24.dp), tint = if (highlight) app.musicflow.core.designsystem.theme.onAccent(accent) else accent) }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f).padding(end = 8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
    }
}

@Composable
fun EntityRow(title: String, subtitle: String?, artwork: String?, circle: Boolean = false, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 68.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Artwork(artwork, Modifier.size(56.dp), shape = if (circle) androidx.compose.foundation.shape.CircleShape else androidx.compose.foundation.shape.RoundedCornerShape(10.dp))
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = androidx.compose.ui.text.font.FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
}

private fun LibTab.label() = when (this) {
    LibTab.PLAYLISTS -> R.string.lib_playlists
    LibTab.SONGS -> R.string.lib_songs
    LibTab.ALBUMS -> R.string.lib_albums
    LibTab.ARTISTS -> R.string.lib_artists
}
