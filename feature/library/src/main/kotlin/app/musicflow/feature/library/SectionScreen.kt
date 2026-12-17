package app.musicflow.feature.library

import android.os.Build
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Row
import androidx.activity.compose.BackHandler
import androidx.compose.runtime.remember
import app.musicflow.core.common.TextMatching
import app.musicflow.core.designsystem.component.MusicSearchField
import app.musicflow.core.designsystem.component.PillChip
import app.musicflow.data.repositories.MixPeriod
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Wifi
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import app.musicflow.core.designsystem.component.SkeletonTrackRows
import app.musicflow.core.designsystem.component.TrackRow
import app.musicflow.core.designsystem.component.errorMessage
import app.musicflow.core.designsystem.navigation.LibrarySection
import app.musicflow.core.designsystem.navigation.LocalNavigator
import app.musicflow.core.designsystem.navigation.LocalTrackMenu
import java.text.DateFormat
import java.util.Date

@Composable
fun sectionTitle(s: LibrarySection) = stringResource(
    when (s) {
        LibrarySection.FAVORITES -> R.string.lib_favorites
        LibrarySection.RECENT -> R.string.lib_recent
        LibrarySection.MOST_PLAYED -> R.string.lib_most_played
        LibrarySection.HISTORY -> R.string.lib_history
        LibrarySection.LOCAL -> R.string.lib_local
        LibrarySection.DOWNLOADS -> R.string.lib_downloads
    },
)

@Composable
fun LibrarySectionScreen(contentPadding: PaddingValues, vm: LibrarySectionViewModel = hiltViewModel()) {
    val nav = LocalNavigator.current
    val menu = LocalTrackMenu.current
    val content by vm.content.collectAsStateWithLifecycle()
    val period by vm.period.collectAsStateWithLifecycle()
    val mix by vm.mix.collectAsStateWithLifecycle()
    val radio by vm.radioHistory.collectAsStateWithLifecycle()
    var showRadio by rememberSaveable { mutableStateOf(false) }
    val title = sectionTitle(vm.section)
    var query by rememberSaveable(vm.section) { mutableStateOf("") }
    val filtering = query.isNotBlank()
    val songs = when (val list = content) {
        is SectionContent.Tracks -> list.tracks
        is SectionContent.Downloads -> list.tracks
        else -> emptyList()
    }
    val filtered = remember(songs, query) {
        if (filtering) songs.filter(TextMatching.trackFilter(query)) else songs
    }
    BackHandler(query.isNotEmpty()) { query = "" }
    var confirmCancel by rememberSaveable { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { vm.refresh() }

    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = contentPadding.calculateBottomPadding() + 16.dp)) {
        item {
            BackBar({ if (query.isNotEmpty()) query = "" else nav.back() }, title) {
                if (vm.section == LibrarySection.HISTORY) IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.lib_clear_history)) }
                if (!filtering && vm.section == LibrarySection.DOWNLOADS && (content as? SectionContent.Downloads)?.tracks?.isNotEmpty() == true) {
                    IconButton(onClick = { confirmClear = true }) { Icon(Icons.Rounded.DeleteSweep, stringResource(R.string.lib_downloads_delete_all)) }
                }
            }
        }
        if (songs.size > 1 || query.isNotEmpty()) item(key = "section-search") {
            MusicSearchField(
                value = query, onValueChange = { query = it },
                hint = stringResource(R.string.lib_find_songs), clearLabel = stringResource(R.string.lib_clear_query),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
        }
        if (filtering && filtered.isEmpty()) {
            item { MessageState(stringResource(R.string.lib_no_results)) }
            return@LazyColumn
        }
        if (vm.section == LibrarySection.HISTORY) {
            item {
                Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp)) {
                    PillChip(title, !showRadio && period == null, { showRadio = false; vm.period.value = null }, Modifier.padding(end = 6.dp))
                    PillChip(stringResource(R.string.lib_radio_session), showRadio, { showRadio = true; vm.period.value = null }, Modifier.padding(end = 6.dp))
                    MixPeriod.entries.forEach { option ->
                        PillChip(stringResource(option.label()), period == option, { showRadio = false; vm.period.value = option }, Modifier.padding(end = 6.dp))
                    }
                }
            }
            if (showRadio) {
                item { Text(stringResource(R.string.lib_radio_hint), Modifier.padding(16.dp)) }
                items(radio) { query -> TextButton(onClick = { nav.openSearch(query) }) { Text(query) } }
                return@LazyColumn
            }
            if (period != null) {
                val current = mix?.takeIf { it.first == period }?.second
                if (current == null) item { SkeletonTrackRows() }
                else if (current.tracks.isEmpty()) item { MessageState(stringResource(R.string.lib_section_empty)) }
                else {
                    item {
                        Column(Modifier.padding(horizontal = 16.dp)) {
                            Text(stringResource(R.string.lib_stats, current.plays, current.minutes))
                            Row {
                                TextButton(onClick = { vm.play(current.tracks, 0, source = title) }) { Text(stringResource(R.string.lib_play)) }
                                TextButton(onClick = { vm.play(current.tracks, 0, true, title) }) { Text(stringResource(R.string.lib_shuffle)) }
                            }
                        }
                    }
                    itemsIndexed(current.tracks, key = { _, t -> t.id.value }) { i, t ->
                        TrackRow(t, onClick = { vm.play(current.tracks, i, source = title) }, onMore = { menu.open(t) }, leadingIndex = i + 1)
                    }
                }
                return@LazyColumn
            }
        }
        when (val c = content) {
            SectionContent.Loading -> item { SkeletonTrackRows() }
            SectionContent.NeedsPermission -> item {
                MessageState(
                    stringResource(R.string.lib_local_permission_title), body = stringResource(R.string.lib_local_permission_body),
                    icon = Icons.Rounded.PhoneAndroid, actionLabel = stringResource(R.string.lib_allow),
                    onAction = { permission.launch(vm.localPermission) },
                )
            }
            is SectionContent.Tracks -> {
                if (filtered.isEmpty()) item { MessageState(stringResource(R.string.lib_section_empty)) }
                else {
                    item {
                        androidx.compose.foundation.layout.Row(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                            androidx.compose.material3.Button(onClick = { vm.play(filtered, 0, source = title) }) { Text(stringResource(R.string.lib_play)) }
                            androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                            androidx.compose.material3.FilledTonalButton(onClick = { vm.play(filtered, 0, shuffle = true, source = title) }) { Text(stringResource(R.string.lib_shuffle)) }
                            if (vm.section == LibrarySection.FAVORITES) {
                                val (onDownload, all) = rememberListDownload(filtered)
                                onDownload?.let {
                                    androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                                    androidx.compose.material3.FilledTonalIconButton(onClick = it, enabled = !all) {
                                        Icon(if (all) Icons.Rounded.DownloadDone else Icons.Rounded.Download, stringResource(if (all) R.string.lib_all_downloaded else R.string.lib_download_all))
                                    }
                                }
                            }
                        }
                    }
                    itemsIndexed(filtered, key = { _, t -> t.id.value }) { i, t ->
                        TrackRow(t, onClick = { vm.play(filtered, i, source = title) }, onMore = { menu.open(t) }, leadingIndex = if (!filtering && vm.section == LibrarySection.MOST_PLAYED) i + 1 else null)
                    }
                }
            }
            is SectionContent.Downloads -> {
                if (!filtering) item {
                    val limit by vm.downloadLimit.collectAsStateWithLifecycle()
                    Text(stringResource(R.string.lib_limit), Modifier.padding(horizontal = 16.dp))
                    if (limit > 0) {
                        val budget = limit * 1_073_741_824L
                        val fraction = (c.usedBytes.toFloat() / budget).coerceIn(0f, 1f)
                        Column(Modifier.padding(horizontal = 16.dp, vertical = 6.dp)) {
                            androidx.compose.material3.LinearProgressIndicator(
                                progress = { fraction }, modifier = Modifier.fillMaxWidth(),
                            )
                            val remaining = (budget - c.usedBytes).coerceAtLeast(0)
                            val free = android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current, remaining)
                            Text(stringResource(R.string.lib_remaining, free), style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    androidx.compose.foundation.layout.FlowRow(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
                        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(0, 1, 5, 10, 20).forEach { gib ->
                            PillChip(
                                if (gib == 0) stringResource(R.string.lib_unlimited) else stringResource(R.string.lib_gib, gib),
                                limit == gib, { vm.setDownloadLimit(gib) }, Modifier.padding(vertical = 4.dp), compact = true,
                            )
                        }
                    }
                }
                if (filtered.isEmpty() && c.pending.isEmpty()) item { MessageState(stringResource(R.string.lib_downloads_empty_title), body = stringResource(R.string.lib_downloads_empty), icon = Icons.Rounded.Download) }
                if (filtered.isNotEmpty()) item {
                    Column(Modifier.padding(horizontal = 16.dp, vertical = 4.dp)) {
                        Text(
                            if (filtering) trackCount(filtered.size) else trackCount(filtered.size) + " · " + stringResource(R.string.lib_downloads_used, android.text.format.Formatter.formatShortFileSize(androidx.compose.ui.platform.LocalContext.current, c.usedBytes)),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        androidx.compose.foundation.layout.Row(Modifier.padding(top = 8.dp)) {
                            androidx.compose.material3.Button(onClick = { vm.play(filtered, 0, source = title) }) { Text(stringResource(R.string.lib_play)) }
                            androidx.compose.foundation.layout.Spacer(Modifier.padding(4.dp))
                            androidx.compose.material3.FilledTonalButton(onClick = { vm.play(filtered, 0, shuffle = true, source = title) }) { Text(stringResource(R.string.lib_shuffle)) }
                        }
                    }
                }
                val pending = if (filtering) emptyList() else c.pending
                val failed = pending.filter { it.second is app.musicflow.playback.download.DownloadProgress.Failed }
                if (pending.size > 1) item {
                    TextButton(onClick = { confirmCancel = true }) {
                        Text(stringResource(R.string.lib_cancel_all, pending.size))
                    }
                }
                if (failed.size > 1) item {
                    TextButton(onClick = { vm.retryFailed(failed.map { it.first }) }) {
                        Text(stringResource(R.string.lib_retry_all, failed.size))
                    }
                }
                items(pending, key = { "p" + it.first.id.value }) { (t, p) ->
                    TrackRow(t, onClick = {
                        if (p is app.musicflow.playback.download.DownloadProgress.Failed) vm.retryDownload(t)
                        else vm.cancelDownload(t)
                    }, trailing = {
                        when (p) {
                            is app.musicflow.playback.download.DownloadProgress.Failed -> TextButton(onClick = { vm.retryDownload(t) }) { Text(stringResource(R.string.lib_retry)) }
                            is app.musicflow.playback.download.DownloadProgress.Running -> p.fraction?.let { androidx.compose.material3.CircularProgressIndicator(progress = { it }, Modifier.size(24.dp), strokeWidth = 3.dp) }
                                ?: androidx.compose.material3.CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
                            app.musicflow.playback.download.DownloadProgress.Queued -> Icon(Icons.Rounded.Schedule, stringResource(R.string.lib_download_waiting), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            app.musicflow.playback.download.DownloadProgress.WaitingForWifi -> Icon(Icons.Rounded.Wifi, stringResource(R.string.lib_download_wifi), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        IconButton(onClick = { vm.cancelDownload(t) }) { Icon(Icons.Rounded.Close, stringResource(R.string.lib_cancel)) }
                    })
                    val status = when (p) {
                        is app.musicflow.playback.download.DownloadProgress.Running -> p.fraction?.let {
                            stringResource(R.string.lib_downloading_percent, (it * 100).toInt())
                        }
                        app.musicflow.playback.download.DownloadProgress.WaitingForWifi -> stringResource(R.string.lib_download_wifi)
                        app.musicflow.playback.download.DownloadProgress.Queued -> stringResource(R.string.lib_download_waiting)
                        else -> null
                    }
                    if (status != null) Text(
                        status, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 78.dp, end = 16.dp, bottom = 6.dp),
                    )
                    (p as? app.musicflow.playback.download.DownloadProgress.Failed)?.let { f ->
                        Text(stringResource(R.string.lib_download_failed, if (f.error.cause is app.musicflow.playback.download.DownloadQuotaExceeded) stringResource(R.string.lib_limit_reached) else errorMessage(f.error)), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(start = 78.dp, end = 16.dp, bottom = 6.dp))
                    }
                }
                itemsIndexed(filtered, key = { _, t -> t.id.value }) { i, t ->
                    TrackRow(t, onClick = { vm.play(filtered, i, source = title) }, onMore = { menu.open(t) })
                }
            }
            is SectionContent.History -> {
                if (c.entries.isEmpty()) item { MessageState(stringResource(R.string.lib_section_empty)) }
                val fmt = DateFormat.getDateInstance(DateFormat.MEDIUM)
                // Tapping a song plays it and then the following songs of the list (not just one).
                val all = c.entries.map { it.track }
                c.entries.groupBy { fmt.format(Date(it.playedAt)) }.forEach { (day, list) ->
                    item(key = "d$day") { Text(day, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp)) }
                    items(list, key = { "e${it.eventId}" }) { e -> TrackRow(e.track, onClick = { vm.play(all, c.entries.indexOf(e), source = title) }, onMore = { menu.open(e.track) }) }
                }
            }
        }
    }
    if (confirmCancel) ConfirmDialog(
        stringResource(R.string.lib_stop_queue), stringResource(R.string.lib_stop_queue_body),
        stringResource(R.string.lib_stop_queue), { confirmCancel = false }, vm::cancelAllDownloads,
    )
    if (confirmClear && vm.section == LibrarySection.DOWNLOADS) ConfirmDialog(stringResource(R.string.lib_downloads_delete_all), stringResource(R.string.lib_downloads_delete_all_body), stringResource(R.string.lib_delete), { confirmClear = false }, { vm.deleteAllDownloads() })
    else if (confirmClear) ConfirmDialog(stringResource(R.string.lib_clear_history), stringResource(R.string.lib_clear_history_body), stringResource(R.string.lib_clear), { confirmClear = false }, vm::clearHistory)
}

@Suppress("unused")
private val isTiramisu = Build.VERSION.SDK_INT >= 33

private fun MixPeriod.label() = when (this) {
    MixPeriod.WEEK -> R.string.lib_week
    MixPeriod.YEAR -> R.string.lib_year
    MixPeriod.REDISCOVER -> R.string.lib_rediscover
    MixPeriod.DISCOVERIES -> R.string.lib_discoveries
}
