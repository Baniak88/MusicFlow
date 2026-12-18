package app.musicflow.feature.home

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.musicflow.core.model.Artist
import app.musicflow.core.model.NetworkStatus
import app.musicflow.core.model.Track
import app.musicflow.core.network.ConnectivityMonitor
import app.musicflow.data.repositories.AppUpdateRepository
import app.musicflow.data.repositories.HomeRepository
import app.musicflow.data.repositories.UpdateInfo
import app.musicflow.data.repositories.LibraryRepository
import app.musicflow.data.repositories.OnlineHome
import app.musicflow.data.repositories.SettingsRepository
import app.musicflow.playback.engine.PlaybackEngine
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.util.Calendar
import javax.inject.Inject

enum class Greeting { MORNING, AFTERNOON, EVENING, NIGHT }

data class LocalHome(
    val recentlyPlayed: List<Track> = emptyList(),
    val continueListening: List<Track> = emptyList(),
    val favoriteArtists: List<Artist> = emptyList(),
    val mostPlayed: List<Track> = emptyList(),
    val favoritesCount: Int = 0,
)

sealed interface OnlineState {
    data object Loading : OnlineState
    data class Loaded(val home: OnlineHome) : OnlineState
    data class Failed(val error: Throwable) : OnlineState
    data object Disabled : OnlineState
}

@HiltViewModel
class HomeViewModel @Inject constructor(
    library: LibraryRepository,
    private val home: HomeRepository,
    private val settings: SettingsRepository,
    connectivity: ConnectivityMonitor,
    val playback: PlaybackEngine,
    private val updates: AppUpdateRepository,
    private val installer: app.musicflow.data.repositories.AppUpdateInstaller,
) : ViewModel() {

    val installState: StateFlow<app.musicflow.data.repositories.InstallState> = installer.state

    /** Downloads, verifies and installs the update; Android may ask the user to confirm. */
    fun installUpdate() { val u = update.value ?: return; viewModelScope.launch { installer.install(u, interactive = true) } }

    /** A newer MusicFlow build published on GitHub (null when up to date or checks are off). */
    val update: StateFlow<UpdateInfo?> = updates.available
    private val _updateDismissed = MutableStateFlow(false)
    val updateDismissed: StateFlow<Boolean> = _updateDismissed
    fun dismissUpdate() { _updateDismissed.value = true }

    val greeting: Greeting = when (Calendar.getInstance().get(Calendar.HOUR_OF_DAY)) {
        in 5..11 -> Greeting.MORNING
        in 12..17 -> Greeting.AFTERNOON
        in 18..22 -> Greeting.EVENING
        else -> Greeting.NIGHT
    }

    val local: StateFlow<LocalHome> = combine(
        library.recentlyPlayed(20), library.continueListening(10), library.favoriteArtists, library.mostPlayed(10), library.favoriteIds,
    ) { recent, cont, artists, most, favs ->
        LocalHome(recent, cont, artists, most, favs.size)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LocalHome())

    val network: StateFlow<NetworkStatus> = connectivity.status

    private val _online = MutableStateFlow<OnlineState>(OnlineState.Loading)
    val online: StateFlow<OnlineState> = _online
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing

    init {
        refresh(force = false)
        // Throttled to once every 6 h and a no-op when disabled in Settings.
        viewModelScope.launch { updates.check() }
        // Reload when we come back online or the provider is toggled.
        viewModelScope.launch {
            connectivity.status.map { it.isConnected }.distinctUntilChanged().drop(1).collect { if (it) refresh(force = false) }
        }
        viewModelScope.launch {
            settings.settings.map { Triple(it.youtubeProviderEnabled, it.discoveryMode, it.youtubeConsent) }.distinctUntilChanged().drop(1).collect { refresh() }
        }
    }

    /**
     * Rebuilds Home from the providers. Without [force] (app start, network back), a Home built
     * less than [FRESH_MS] ago is kept: each rebuild sends dozens of YouTube requests, and
     * bursts from one address are what YouTube's bot check reacts to.
     */
    fun refresh(force: Boolean = true) {
        viewModelScope.launch {
            val s0 = settings.current()
            // Instant start: the last Home is shown at once and replaced when the fresh one is ready.
            if (_online.value !is OnlineState.Loaded && s0.youtubeProviderEnabled) {
                home.cached()?.let { _online.value = OnlineState.Loaded(it) }
            }
            val shown = (_online.value as? OnlineState.Loaded)?.home
            if (!force && s0.youtubeProviderEnabled && shown != null && System.currentTimeMillis() - shown.builtAt in 0 until FRESH_MS) return@launch
            if (_online.value is OnlineState.Loaded) _refreshing.value = true else _online.value = OnlineState.Loading
            val s = settings.current()
            _online.value = if (!s.youtubeProviderEnabled) OnlineState.Disabled else app.musicflow.core.common.runCatchingCancellable { home.load() }.fold(
                onSuccess = { playback.prefetch(it.quickPicks); OnlineState.Loaded(it) },
                // Keep showing the cached Home when the refresh fails (offline, provider hiccup).
                onFailure = { e -> (_online.value as? OnlineState.Loaded) ?: OnlineState.Failed(e) },
            )
            _refreshing.value = false
        }
    }

    private companion object {
        const val FRESH_MS = 30 * 60_000L
    }

    fun play(tracks: List<Track>, index: Int = 0, source: String? = null) = playback.play(tracks, index, source = source)
    fun shuffle(tracks: List<Track>) = playback.play(tracks, 0, shuffle = true)
}
