package app.musicflow.core.designsystem.navigation

import androidx.compose.runtime.staticCompositionLocalOf
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.Track

/**
 * Navigation entry points shared by all features. Implemented once in the app module, so
 * feature modules never depend on each other.
 */
interface AppNavigator {
    fun openCollection(id: MediaId)
    fun openArtist(id: MediaId)
    fun openUserPlaylist(id: Long)
    fun openCategory(name: String)
    fun openLibrarySection(section: LibrarySection)
    fun openSearch(query: String? = null)
    fun openSettings()
    fun openDiagnostics()
    fun openLicenses()
    fun openEqualizer()
    fun openPlayer()
    fun back()
}

enum class LibrarySection { FAVORITES, RECENT, MOST_PLAYED, HISTORY, LOCAL, DOWNLOADS }

/** Opens the contextual track menu (play next, add to playlist, go to artist…). */
fun interface TrackMenu {
    /** Opens the menu for [track]; [extra] adds a list-specific action (e.g. "Remove from playlist"). */
    fun open(track: Track, extra: TrackMenuAction?)

    fun open(track: Track) = open(track, null)
}

/** An action that belongs to the list the menu was opened from, shown at the end of the menu. */
data class TrackMenuAction(val label: String, val onClick: () -> Unit)

val LocalNavigator = staticCompositionLocalOf<AppNavigator> { error("AppNavigator not provided") }
val LocalTrackMenu = staticCompositionLocalOf { TrackMenu { _, _ -> } }

/** Emits when the user taps the bottom-bar tab they are already on, at its root: scroll to the top. */
val LocalScrollToTop = staticCompositionLocalOf<kotlinx.coroutines.flow.Flow<Unit>> { kotlinx.coroutines.flow.emptyFlow() }

/** Scrolls [state] back to the top when the current tab is tapped again. */
@androidx.compose.runtime.Composable
fun ScrollToTopOnReselect(state: androidx.compose.foundation.lazy.LazyListState) {
    val events = LocalScrollToTop.current
    androidx.compose.runtime.LaunchedEffect(events, state) { events.collect { state.animateScrollToItem(0) } }
}

@androidx.compose.runtime.Composable
fun ScrollToTopOnReselect(state: androidx.compose.foundation.lazy.grid.LazyGridState) {
    val events = LocalScrollToTop.current
    androidx.compose.runtime.LaunchedEffect(events, state) { events.collect { state.animateScrollToItem(0) } }
}

/** MediaId values of tracks saved for offline playback (rows show a small "downloaded" mark). */
val LocalDownloadedIds = androidx.compose.runtime.compositionLocalOf { emptySet<String>() }

/** App-wide snackbar host, so any screen can show transient feedback. */
val LocalSnackbarHost = staticCompositionLocalOf { androidx.compose.material3.SnackbarHostState() }
