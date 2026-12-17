package app.musicflow.feature.library

import app.musicflow.core.designsystem.component.MusicSearchField
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.rounded.Sort
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.SelectAll
import androidx.compose.material.icons.rounded.Deselect
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.graphics.vector.ImageVector
import app.musicflow.core.common.Formatting
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.TextButton
import androidx.compose.runtime.remember
import app.musicflow.core.common.TextMatching
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import app.musicflow.core.designsystem.component.ReorderHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.musicflow.core.designsystem.component.MessageState
import app.musicflow.core.designsystem.component.TrackRow
import app.musicflow.core.designsystem.navigation.LocalNavigator
import app.musicflow.core.designsystem.navigation.LocalTrackMenu
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun UserPlaylistScreen(contentPadding: PaddingValues, vm: UserPlaylistViewModel = hiltViewModel()) {
    val nav = LocalNavigator.current
    val menu = LocalTrackMenu.current
    val playlist by vm.playlist.collectAsStateWithLifecycle()
    val offline by vm.offline.collectAsStateWithLifecycle()
    val original by vm.entries.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    var sort by rememberSaveable { mutableStateOf(PlaylistOrder.MANUAL) }
    val selectionSaver = remember {
        androidx.compose.runtime.saveable.Saver<Set<Long>, LongArray>(
            save = { it.toLongArray() }, restore = { it.toSet() },
        )
    }
    var selected by rememberSaveable(stateSaver = selectionSaver) { mutableStateOf(emptySet<Long>()) }
    var confirm by remember { mutableStateOf(false) }
    val undoCount by vm.undoCount.collectAsStateWithLifecycle()
    val ranks = if (sort == PlaylistOrder.PLAYS) vm.playRank.collectAsStateWithLifecycle().value else emptyMap()
    val entries = remember(original, query, sort, ranks) {
        val matches = TextMatching.trackFilter(query)
        val filtered = if (query.isBlank()) original else original.filter { matches(it.track) }
        when (sort) {
            PlaylistOrder.MANUAL -> filtered
            PlaylistOrder.PLAYS -> filtered.sortedBy { ranks[it.track.id] ?: Int.MAX_VALUE }
            PlaylistOrder.TITLE -> filtered.sortedBy { it.track.title.lowercase() }
            PlaylistOrder.ARTIST -> filtered.sortedBy { it.track.artistLine.lowercase() }
            PlaylistOrder.NEWEST -> filtered.sortedByDescending { it.addedAt }
        }
    }
    val picked = remember(entries, selected) { entries.filter { it.entryId in selected } }
    val selecting = picked.isNotEmpty()
    val group = if (selecting) picked else entries
    val canDrag = !selecting && sort == PlaylistOrder.MANUAL && query.isBlank()
    fun toggle(id: Long) {
        selected = if (id in selected) selected - id else selected + id
    }
    fun back() {
        when {
            selecting -> selected = emptySet()
            query.isNotEmpty() -> query = ""
            else -> nav.back()
        }
    }
    BackHandler(selecting || query.isNotEmpty()) { back() }
    var overflow by rememberSaveable { mutableStateOf(false) }
    var rename by rememberSaveable { mutableStateOf(false) }
    var delete by rememberSaveable { mutableStateOf(false) }
    val exporter = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri -> uri?.let(vm::export) }
    val removeLabel = stringResource(R.string.lib_remove_from_playlist)
    LibraryEventsEffect(vm.events)

    val listState = rememberLazyListState()
    val reorderState = rememberReorderableLazyListState(listState) { from, to ->
        val fromIdx = entries.indexOfFirst { it.entryId == from.key }
        val toIdx = entries.indexOfFirst { it.entryId == to.key }
        if (canDrag && fromIdx >= 0 && toIdx >= 0) vm.move(fromIdx, toIdx)
    }
    val name = playlist?.name.orEmpty()
    val duration = remember(entries) {
        if (entries.isEmpty() || entries.any { (it.track.durationMs ?: 0) <= 0 }) null
        else Formatting.duration(entries.sumOf { it.track.durationMs ?: 0L })
    }

    val (onDownload, allDownloaded) = rememberListDownload(group.map { it.track })
    Column(Modifier.fillMaxSize()) {
        if (selecting) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainer) {
                Column(Modifier.statusBarsPadding().padding(horizontal = 8.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        TextButton(onClick = { selected = emptySet() }) { Text(stringResource(R.string.lib_cancel)) }
                        Text(
                            name, modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
                            style = MaterialTheme.typography.titleMedium, maxLines = 1,
                            overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                        )
                        TextButton(onClick = { confirm = true }) {
                            Text(stringResource(R.string.lib_remove_count, picked.size), color = MaterialTheme.colorScheme.error)
                        }
                    }
                    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                        androidx.compose.material3.FilledIconButton(onClick = { vm.playGroup(picked) }) {
                            Icon(Icons.Rounded.PlayArrow, stringResource(R.string.lib_play))
                        }
                        IconButton(onClick = { vm.playGroup(picked, shuffle = true) }) {
                            Icon(Icons.Rounded.Shuffle, stringResource(R.string.lib_shuffle))
                        }
                        IconButton(onClick = { vm.enqueue(picked); selected = emptySet() }) {
                            Icon(Icons.AutoMirrored.Rounded.QueueMusic, stringResource(R.string.lib_add_to_queue))
                        }
                        onDownload?.let {
                            IconButton(onClick = it, enabled = !allDownloaded) {
                                Icon(if (allDownloaded) Icons.Rounded.DownloadDone else Icons.Rounded.Download,
                                    stringResource(if (allDownloaded) R.string.lib_all_downloaded else R.string.lib_download_all))
                            }
                        }
                    }
                }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
            if (!selecting) item(key = "header") {
                CollectionHeader(
                    onDownload = onDownload, allDownloaded = allDownloaded,
                    title = name,
                    subtitle = listOfNotNull(trackCount(entries.size), duration).joinToString(" · "),
                    artworkUrl = original.firstOrNull()?.track?.artworkUrl,
                    onBack = ::back,
                    // Keep search at the same height even when the last match disappears.
                    playbackEnabled = entries.isNotEmpty(),
                    onPlay = if (original.isNotEmpty()) ({ vm.playGroup(group) }) else null,
                    onShuffle = if (original.isNotEmpty()) ({ vm.playGroup(group, shuffle = true) }) else null,
                    actions = {
                        Box {
                            IconButton(onClick = { overflow = true }) { Icon(Icons.Rounded.MoreVert, stringResource(R.string.lib_more)) }
                            DropdownMenu(overflow, { overflow = false }) {
                                if (undoCount > 0) DropdownMenuItem(
                                    text = { Text(stringResource(R.string.lib_undo_latest, undoCount)) },
                                    onClick = { overflow = false; vm.undoLatest() },
                                )
                                DropdownMenuItem(
                                    text = { Text(stringResource(if (offline) R.string.lib_stop_sync else R.string.lib_start_sync)) },
                                    onClick = { overflow = false; vm.setOffline(!offline) },
                                )
                                DropdownMenuItem(text = { Text(stringResource(R.string.lib_rename)) }, onClick = { overflow = false; rename = true })
                                DropdownMenuItem(text = { Text(stringResource(R.string.lib_export_m3u)) }, onClick = { overflow = false; exporter.launch("$name.m3u") })
                                DropdownMenuItem(text = { Text(stringResource(R.string.lib_delete)) }, onClick = { overflow = false; delete = true })
                            }
                        }
                    },
                )
            }
            if (original.isNotEmpty()) item(key = "tools") {
                MusicSearchField(
                    value = query, onValueChange = { query = it; selected = emptySet() },
                    hint = stringResource(R.string.lib_filter), clearLabel = stringResource(R.string.lib_clear_filter),
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        PlaylistAction(
                            stringResource(if (sort == PlaylistOrder.MANUAL) R.string.lib_sort else sort.label),
                            Icons.AutoMirrored.Rounded.Sort, active = sort != PlaylistOrder.MANUAL,
                        ) { expanded = true }
                        DropdownMenu(expanded, { expanded = false }) {
                            PlaylistOrder.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(stringResource(option.label)) },
                                    modifier = Modifier.semantics { this.selected = option == sort },
                                    trailingIcon = { if (sort == option) Icon(Icons.Rounded.Check, null) },
                                    onClick = { sort = option; expanded = false },
                                )
                            }
                        }
                    }
                    val allSelected = selecting && picked.size == entries.size
                    PlaylistAction(
                        stringResource(if (allSelected) R.string.lib_deselect_all else R.string.lib_select_all),
                        if (allSelected) Icons.Rounded.Deselect else Icons.Rounded.SelectAll,
                        active = allSelected, enabled = entries.isNotEmpty(),
                    ) {
                        selected = if (allSelected) emptySet() else entries.map { it.entryId }.toSet()
                    }
                    if (query.isBlank()) {
                        val duplicates = remember(original) {
                            val seen = mutableSetOf<String>()
                            original.filterNot { seen.add(it.track.id.value) }.map { it.entryId }.toSet()
                        }
                        if (duplicates.isNotEmpty()) PlaylistAction(
                            stringResource(R.string.lib_duplicates, duplicates.size), Icons.Rounded.ContentCopy,
                        ) { selected = duplicates }
                    }
                }
            }
            if (entries.isEmpty() && original.isNotEmpty()) item { MessageState(stringResource(R.string.lib_no_results)) }
            if (original.isEmpty()) item(key = "empty") { MessageState(stringResource(R.string.lib_empty_playlist), body = stringResource(R.string.lib_empty_playlist_body)) }
            itemsIndexed(entries, key = { _, entry -> entry.entryId }) { index, entry ->
                ReorderableItem(reorderState, key = entry.entryId) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "drag")
                    Surface(shadowElevation = elevation, color = MaterialTheme.colorScheme.background) {
                        TrackRow(
                            entry.track,
                            modifier = Modifier.semantics {
                                if (selecting) this.selected = entry.entryId in selected
                            },
                            onClick = { if (selecting) toggle(entry.entryId) else vm.playGroup(entries, index) },
                            onLongClick = { toggle(entry.entryId) },
                            // Removing is in the ⋯ menu (with Undo), not a button in the row, so it is never accidental.
                            onMore = if (selecting) null else ({
                                val action = app.musicflow.core.designsystem.navigation.TrackMenuAction(removeLabel) {
                                    vm.remove(listOf(entry))
                                }
                                menu.open(entry.track, action)
                            }),
                            trailing = {
                                if (selecting) Checkbox(
                                    entry.entryId in selected, onCheckedChange = null, modifier = Modifier.padding(start = 14.dp),
                                )
                                else if (canDrag) ReorderHandle(
                                    index, entries.size, stringResource(R.string.lib_reorder),
                                    Modifier.draggableHandle(onDragStopped = { vm.commitOrder() }),
                                ) { to ->
                                    vm.move(index, to)
                                    vm.commitOrder()
                                }
                            },
                        )
                    }
                }
            }
        }

    }
    if (confirm && selecting) ConfirmDialog(removeLabel, stringResource(R.string.lib_remove_q, picked.size), removeLabel, {
        confirm = false
    }) {
        vm.remove(picked)
        selected = emptySet()
        confirm = false
    }
    if (rename) TextInputDialog(stringResource(R.string.lib_rename), initial = name, confirm = stringResource(R.string.lib_save), label = stringResource(R.string.lib_name), onDismiss = { rename = false }, onConfirm = vm::rename)
    if (delete) ConfirmDialog(stringResource(R.string.lib_delete_q), stringResource(R.string.lib_delete_body, name), stringResource(R.string.lib_delete), onDismiss = { delete = false }) {
        vm.delete { nav.back() }
    }
}

@Composable
private fun PlaylistAction(
    label: String,
    icon: ImageVector,
    active: Boolean = false,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (active) colors.primaryContainer else colors.onSurface.copy(alpha = 0.08f),
            contentColor = if (active) colors.onPrimaryContainer else colors.onSurface,
        ),
    ) {
        Icon(icon, null, Modifier.size(18.dp))
        Text(label, Modifier.padding(start = 6.dp), style = MaterialTheme.typography.labelMedium)
    }
}

private enum class PlaylistOrder(val label: Int) {
    MANUAL(R.string.lib_manual), TITLE(R.string.lib_by_title),
    ARTIST(R.string.lib_by_artist), NEWEST(R.string.lib_newest), PLAYS(R.string.lib_most_played),
}
