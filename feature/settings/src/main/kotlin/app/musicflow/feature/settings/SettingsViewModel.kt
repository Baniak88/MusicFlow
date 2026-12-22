package app.musicflow.feature.settings

import android.content.Context
import android.net.Uri
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.musicflow.core.common.AppInfo
import app.musicflow.core.common.DiagnosticEvent
import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.common.Sanitizer
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.BufferProfile
import app.musicflow.core.model.NetworkStatus
import app.musicflow.core.model.ThemeMode
import app.musicflow.core.model.UserSettings
import app.musicflow.core.network.ConnectivityMonitor
import app.musicflow.data.providers.registry.ProviderHealth
import app.musicflow.data.providers.registry.ProviderRegistry
import app.musicflow.data.repositories.LibraryRepository
import app.musicflow.data.repositories.PlaylistRepository
import app.musicflow.data.repositories.SearchRepository
import app.musicflow.data.repositories.SettingsRepository
import app.musicflow.playback.EngineStatus
import app.musicflow.playback.PlaybackRuntime
import app.musicflow.playback.engine.PlaybackEngine
import app.musicflow.playback.engine.PlaybackState
import app.musicflow.playback.service.AudioCacheHolder
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

sealed interface SettingsEvent {
    data class Message(val res: Int, val arg: Any? = null) : SettingsEvent
    data class Error(val error: Throwable) : SettingsEvent
}

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@HiltViewModel
class SettingsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repo: SettingsRepository,
    private val registry: ProviderRegistry,
    private val library: LibraryRepository,
    private val playlists: PlaylistRepository,
    private val search: SearchRepository,
    private val cache: AudioCacheHolder,
    private val updates: app.musicflow.data.repositories.AppUpdateRepository,
    private val installer: app.musicflow.data.repositories.AppUpdateInstaller,
    val appInfo: AppInfo,
) : ViewModel() {
    val settings: StateFlow<UserSettings> = repo.settings.stateIn(viewModelScope, SharingStarted.Eagerly, UserSettings())
    val providers: StateFlow<Map<String, ProviderHealth>> = registry.health
    val cacheUsedBytes = MutableStateFlow(0L)
    private val _events = MutableSharedFlow<SettingsEvent>(extraBufferCapacity = 4)
    val events: SharedFlow<SettingsEvent> = _events

    init { refreshCache() }

    private fun refreshCache() = viewModelScope.launch(Dispatchers.IO) { cacheUsedBytes.value = cache.usedBytes() }

    fun setTheme(v: ThemeMode) = viewModelScope.launch { repo.setThemeMode(v) }
    fun setAccent(v: app.musicflow.core.model.AccentColor) = viewModelScope.launch { repo.setAccent(v) }
    fun setAmoled(v: Boolean) = viewModelScope.launch { repo.setAmoled(v) }
    fun setDynamic(v: Boolean) = viewModelScope.launch { repo.setDynamicColor(v) }
    fun setArtworkColors(v: Boolean) = viewModelScope.launch { repo.setArtworkColors(v) }
    fun setQualityWifi(v: AudioQuality) = viewModelScope.launch { repo.setQualityWifi(v) }
    fun setQualityMobile(v: AudioQuality) = viewModelScope.launch { repo.setQualityMobile(v) }
    fun setBuffer(v: BufferProfile) = viewModelScope.launch { repo.setBufferProfile(v); _events.emit(SettingsEvent.Message(R.string.set_applies_after_restart)) }
    fun setCacheSize(mb: Int) = viewModelScope.launch { repo.setCacheSizeMb(mb); _events.emit(SettingsEvent.Message(R.string.set_applies_after_restart)) }
    fun setNormalization(v: app.musicflow.core.model.NormalizationLevel) = viewModelScope.launch { repo.setNormalization(v) }
    fun setCrossfade(seconds: Int) = viewModelScope.launch { repo.setCrossfadeSeconds(seconds) }
    fun setAutoContinue(v: Boolean) = viewModelScope.launch { repo.setAutoContinue(v) }
    fun setSkipSilence(v: Boolean) = viewModelScope.launch { repo.setSkipSilence(v) }
    fun setCheckUpdates(v: Boolean) = viewModelScope.launch { repo.setCheckUpdates(v) }
    fun setAutoInstall(v: Boolean) = viewModelScope.launch { repo.setAutoInstallUpdates(v) }
    val availableUpdate = updates.available
    val installState = installer.state
    /** Re-read on resume: the user may have just allowed installs in system settings. */
    val canInstall = MutableStateFlow(installer.canInstall())
    fun refreshCanInstall() { canInstall.value = installer.canInstall() }
    fun installPermissionIntent() = installer.permissionIntent()
    fun installUpdate() { val u = updates.available.value ?: return; viewModelScope.launch { installer.install(u, interactive = true) } }
    val checkingUpdates = MutableStateFlow(false)
    fun checkUpdatesNow() = viewModelScope.launch {
        if (checkingUpdates.value) return@launch
        checkingUpdates.value = true
        updates.check(force = true).fold(
            onSuccess = { u -> _events.emit(if (u != null) SettingsEvent.Message(R.string.set_update_found, u.version.toString()) else SettingsEvent.Message(R.string.set_update_none)) },
            onFailure = { _events.emit(SettingsEvent.Message(R.string.set_update_failed)) },
        )
        checkingUpdates.value = false
    }
    fun setLeveling(v: Boolean) = viewModelScope.launch { repo.setVolumeLeveling(v) }
    fun setPauseOnDisconnect(v: Boolean) = viewModelScope.launch { repo.setPauseOnDisconnect(v) }
    fun setDiscovery(v: Boolean) = viewModelScope.launch { repo.setDiscoveryMode(v) }
    fun setYouTube(v: Boolean) = viewModelScope.launch { repo.setYouTubeEnabled(v); registry.setEnabled("yt", v) }
    fun setSoundCloud(v: Boolean) = viewModelScope.launch { repo.setSoundCloudEnabled(v); registry.setEnabled("sc", v) }
    fun setAudius(v: Boolean) = viewModelScope.launch { repo.setAudiusEnabled(v); registry.setEnabled("au", v) }
    fun setHearThis(v: Boolean) = viewModelScope.launch { repo.setHearThisEnabled(v); registry.setEnabled("ht", v) }
    fun setDownloadWifiOnly(v: Boolean) = viewModelScope.launch { repo.setDownloadWifiOnly(v) }
    fun setYouTubeConsent(v: Boolean) = viewModelScope.launch { repo.setYouTubeConsent(v) }
    fun setRadioHttp(v: Boolean) = viewModelScope.launch { repo.setRadioAllowHttp(v) }
    fun setRadio(v: Boolean) = viewModelScope.launch { repo.setRadioEnabled(v); registry.setEnabled("radio", v) }
    fun setMusicBrainz(v: Boolean) = viewModelScope.launch { repo.setMusicBrainzEnabled(v); registry.setEnabled("mbr", v) }
    fun setHistory(v: Boolean) = viewModelScope.launch { repo.setHistoryEnabled(v) }
    fun setDiagnostics(v: Boolean) = viewModelScope.launch { repo.setDiagnosticsEnabled(v) }
    fun setInvidious(v: String) = viewModelScope.launch {
        val stored = repo.setInvidiousInstance(v)
        if (v.isNotBlank() && stored.isEmpty()) _events.emit(SettingsEvent.Message(R.string.set_invidious_invalid))
    }
    fun setCountry(v: String) = viewModelScope.launch { repo.setContentCountry(v); _events.emit(SettingsEvent.Message(R.string.set_applies_after_restart)) }

    fun setLanguage(tag: String) = viewModelScope.launch {
        repo.setLanguage(tag)
        AppCompatDelegate.setApplicationLocales(if (tag.isEmpty()) LocaleListCompat.getEmptyLocaleList() else LocaleListCompat.forLanguageTags(tag))
    }

    fun clearCache() = viewModelScope.launch(Dispatchers.IO) {
        cache.clear(); refreshCache(); _events.emit(SettingsEvent.Message(R.string.set_cache_cleared))
    }
    fun clearHistory() = viewModelScope.launch { library.clearHistory(); _events.emit(SettingsEvent.Message(R.string.set_history_cleared)) }
    fun clearSearchHistory() = viewModelScope.launch { search.clearHistory(); _events.emit(SettingsEvent.Message(R.string.set_search_cleared)) }

    fun backup(uri: Uri) = viewModelScope.launch {
        app.musicflow.core.common.runCatchingCancellable {
            val json = playlists.backup(library.favoriteTracks.first())
            withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "Cannot open output file" }.use { it.write(json.toByteArray()) } }
        }.onSuccess { _events.emit(SettingsEvent.Message(R.string.set_backup_done)) }.onFailure { _events.emit(SettingsEvent.Error(it)) }
    }

    fun restore(uri: Uri) = viewModelScope.launch {
        app.musicflow.core.common.runCatchingCancellable {
            val text = withContext(Dispatchers.IO) { context.contentResolver.openInputStream(uri)?.use { it.readBytes().decodeToString() } }.orEmpty()
            playlists.restore(text) { library.setFavorite(it, true) }
        }.onSuccess { _events.emit(SettingsEvent.Message(R.string.set_restore_done, it)) }.onFailure { _events.emit(SettingsEvent.Error(it)) }
    }
}

@HiltViewModel
class DiagnosticsViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val log: DiagnosticsLog,
    registry: ProviderRegistry,
    connectivity: ConnectivityMonitor,
    runtime: PlaybackRuntime,
    engine: PlaybackEngine,
    val appInfo: AppInfo,
) : ViewModel() {
    val events: StateFlow<List<DiagnosticEvent>> = log.events
    val providers: StateFlow<Map<String, ProviderHealth>> = registry.health
    val activeProvider: String? = registry.primaryCatalog()?.displayName
    val network: StateFlow<NetworkStatus> = connectivity.status
    val engine: StateFlow<EngineStatus> = runtime.status
    val playback: StateFlow<PlaybackState> = engine.state
    private val _exported = MutableSharedFlow<Boolean>(extraBufferCapacity = 1)
    val exported: SharedFlow<Boolean> = _exported

    fun clear() = log.clear()

    /** Builds the report; every line passes through [Sanitizer] (tokens, cookies, signed URLs removed). */
    fun report(): String {
        val e = engine.value
        val header = buildString {
            appendLine("MusicFlow diagnostics")
            appendLine("Version: ${appInfo.versionName} (${appInfo.versionCode}) ${appInfo.buildType}")
            appendLine("Android SDK: ${appInfo.sdkInt}, device: ${appInfo.device}")
            appendLine("Active provider: ${activeProvider ?: "none"}")
            providers.value.values.forEach { appendLine("Provider ${it.providerId}: ${it.status} failures=${it.consecutiveFailures} lastError=${it.lastError}") }
            appendLine("Network: ${network.value}")
            appendLine("Engine: running=${e.serviceRunning} buffering=${e.buffering} autoSkipped=${e.autoSkipped}")
            appendLine("Stream: ${e.stream?.describe()} mime=${e.stream?.mimeType}")
            appendLine("Decoder: ${e.format}")
            appendLine("Last error: ${e.lastError?.let { it::class.simpleName }} ${e.lastErrorMessage}")
        }
        return Sanitizer.sanitize(log.export(header))
    }

    fun export(uri: Uri) = viewModelScope.launch {
        val ok = app.musicflow.core.common.runCatchingCancellable {
            val text = report()
            withContext(Dispatchers.IO) { checkNotNull(context.contentResolver.openOutputStream(uri, "wt")) { "Cannot open output file" }.use { it.write(text.toByteArray()) } }
        }.isSuccess
        _exported.emit(ok)
    }
}
