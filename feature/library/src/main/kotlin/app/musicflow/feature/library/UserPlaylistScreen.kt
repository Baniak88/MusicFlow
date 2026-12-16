package app.musicflow.feature.library

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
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
    var selected by remember { mutableStateOf(emptySet<Long>()) }
    var confirm by remember { mutableStateOf(false) }
    val undoCount by vm.undoCount.collectAsStateWithLifecycle()
    val ranks = if (sort == PlaylistOrder.PLAYS) vm.playRank.collectAsStateWithLifecycle().value else emptyMap()
    val entries = remember(original, query, sort, ranks) {
        val words = query.lowercase().trim().split(Regex("\\s+"))
        val filtered = if (query.isBlank()) original else original.filter {
            val text = "${it.track.title} ${it.track.artistLine}".lowercase()
            val normalized = TextMatching.normalize(text)
            words.all { word ->
                text.contains(word) || TextMatching.normalize(word).let { key ->
                    key.isNotEmpty() && normalized.contains(key)
                }
            }
        }
        when (sort) {
            PlaylistOrder.MANUAL -> filtered
            PlaylistOrder.PLAYS -> filtered.sortedBy { ranks[it.track.id] ?: Int.MAX_VALUE }
            PlaylistOrder.TITLE -> filtered.sortedBy { it.track.title.lowercase() }
            PlaylistOrder.ARTIST -> filtered.sortedBy { it.track.artistLine.lowercase() }
            PlaylistOrder.NEWEST -> filtered.sortedByDescending { it.addedAt }
        }
    }
    val picked = entries.filter { it.entryId in selected }
    val selecting = picked.isNotEmpty()
    val group = if (selecting) picked else entries
    val canDrag = !selecting && sort == PlaylistOrder.MANUAL && query.isBlank()
    fun toggle(id: Long) {
        selected = if (id in selected) selected - id else selected + id
    }
    BackHandler(selecting) { selected = emptySet() }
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

    androidx.compose.foundation.layout.Column(Modifier.fillMaxSize()) {
        if (selecting) {
            Row(Modifier.padding(top = contentPadding.calculateTopPadding()).horizontalScroll(rememberScrollState())) {
                TextButton(onClick = { selected = emptySet() }) { Text(stringResource(R.string.lib_cancel)) }
                TextButton(onClick = { vm.playGroup(picked) }) { Text(stringResource(R.string.lib_play)) }
                TextButton(onClick = { confirm = true }) { Text(stringResource(R.string.lib_remove_count, picked.size)) }
            }
        }
        LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
            item(key = "header") {
                val (onDownload, allDownloaded) = rememberListDownload(group.map { it.track })
                CollectionHeader(
                    onDownload = onDownload, allDownloaded = allDownloaded,
                    title = name,
                    subtitle = if (selecting) stringResource(R.string.lib_selected_count, picked.size) else trackCount(entries.size),
                    artworkUrl = entries.firstOrNull()?.track?.artworkUrl,
                    onBack = nav::back,
                    onPlay = if (entries.isNotEmpty()) ({ vm.playGroup(group) }) else null,
                    onShuffle = if (entries.isNotEmpty()) ({ vm.playGroup(group, shuffle = true) }) else null,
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
                OutlinedTextField(
                    value = query, onValueChange = { query = it; selected = emptySet() },
                    label = { Text(stringResource(R.string.lib_filter)) }, singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                )
                Row(Modifier.horizontalScroll(rememberScrollState())) {
                    var expanded by remember { mutableStateOf(false) }
                    Box {
                        TextButton(onClick = { expanded = true }) { Text(stringResource(sort.label)) }
                        DropdownMenu(expanded, { expanded = false }) {
                            PlaylistOrder.entries.forEach { option ->
                                DropdownMenuItem(text = { Text(stringResource(option.label)) }, onClick = {
                                    sort = option
                                    expanded = false
                                })
                            }
                        }
                    }
                    TextButton(enabled = entries.isNotEmpty(), onClick = { selected = entries.map { it.entryId }.toSet() }) {
                        Text(stringResource(R.string.lib_select_all))
                    }
                    if (query.isBlank()) {
                        val duplicates = remember(original) {
                            val seen = mutableSetOf<String>()
                            original.filterNot { seen.add(it.track.id.value) }.map { it.entryId }.toSet()
                        }
                        if (duplicates.isNotEmpty()) TextButton(onClick = { selected = duplicates }) {
                            Text(stringResource(R.string.lib_duplicates, duplicates.size))
                        }
                    }
                }
            }
            if (entries.isEmpty() && original.isNotEmpty()) item { MessageState(stringResource(R.string.lib_no_results)) }
            if (original.isEmpty()) item(key = "empty") { MessageState(stringResource(R.string.lib_empty_playlist), body = stringResource(R.string.lib_empty_playlist_body)) }
            items(entries, key = { it.entryId }) { entry ->
                ReorderableItem(reorderState, key = entry.entryId) { isDragging ->
                    val elevation by animateDpAsState(if (isDragging) 8.dp else 0.dp, label = "drag")
                    Surface(shadowElevation = elevation, color = MaterialTheme.colorScheme.background) {
                        TrackRow(
                            entry.track,
                            onClick = { if (selecting) toggle(entry.entryId) else vm.playGroup(entries, entries.indexOf(entry)) },
                            onLongClick = { toggle(entry.entryId) },
                            // Removing is in the ⋯ menu (with Undo), not a button in the row, so it is never accidental.
                            onMore = if (selecting) null else ({
                                val action = app.musicflow.core.designsystem.navigation.TrackMenuAction(removeLabel) {
                                    vm.remove(listOf(entry))
                                }
                                menu.open(entry.track, action)
                            }),
                            trailing = {
                                if (selecting) Checkbox(entry.entryId in selected, { toggle(entry.entryId) })
                                else if (canDrag) IconButton(onClick = {}, modifier = Modifier.draggableHandle(onDragStopped = { vm.commitOrder() })) {
                                    Icon(Icons.Rounded.DragHandle, stringResource(R.string.lib_reorder))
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
        vm.delete(); nav.back()
    }
}

private enum class PlaylistOrder(val label: Int) {
    MANUAL(R.string.lib_manual), TITLE(R.string.lib_by_title),
    ARTIST(R.string.lib_by_artist), NEWEST(R.string.lib_newest), PLAYS(R.string.lib_most_played),
}
