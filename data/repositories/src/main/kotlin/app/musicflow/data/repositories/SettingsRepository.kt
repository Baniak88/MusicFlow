package app.musicflow.data.repositories

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.BufferProfile
import app.musicflow.core.model.ThemeMode
import app.musicflow.core.model.UserSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

private val Context.settingsStore: DataStore<Preferences> by preferencesDataStore("settings")

/** User preferences, persisted with Jetpack DataStore. */
@Singleton
/**
 * "yewtu.be", "https://inv.example.org/" → "https://yewtu.be", "https://inv.example.org".
 * Plain HTTP and anything that is not a host name are refused (empty result).
 */
fun invidiousOrigin(input: String): String {
    val t = input.trim().removeSuffix("/")
    if (t.isEmpty() || t.startsWith("http://", ignoreCase = true)) return ""
    val url = (if (t.contains("://")) t else "https://$t").toHttpUrlOrNull() ?: return ""
    if (url.scheme != "https" || url.host.isBlank() || !url.host.contains('.')) return ""
    return "https://" + url.host + (if (url.port != 443) ":" + url.port else "")
}

class SettingsRepository internal constructor(private val store: DataStore<Preferences>) {
    @Inject constructor(@ApplicationContext context: Context) : this(context.settingsStore)

    private fun fallbackKey(id: String) = stringPreferencesKey("fallback_$id")
    fun fallbackFor(id: String) = store.data.map { it[fallbackKey(id)] }
    suspend fun setFallback(id: String, provider: String?) {
        store.edit { prefs ->
            if (provider == null) prefs.remove(fallbackKey(id)) else prefs[fallbackKey(id)] = provider
            // A new source choice must not keep replaying the match found under the old one.
            prefs.remove(alternativeKey(id))
        }
    }

    /**
     * The media id that reliably replaced a track its own source refuses for good (e.g. an
     * age-restricted music video replaced by the artist's audio upload), so later plays skip the
     * refused request and the search.
     */
    private fun alternativeKey(id: String) = stringPreferencesKey("altmatch_$id")
    fun alternativeFor(id: String) = store.data.map { it[alternativeKey(id)] }
    suspend fun setAlternative(id: String, alternativeId: String?) {
        store.edit { prefs ->
            if (alternativeId == null) prefs.remove(alternativeKey(id)) else prefs[alternativeKey(id)] = alternativeId
        }
    }

    private val offlineIds = androidx.datastore.preferences.core.stringSetPreferencesKey("offline_playlists")
    private val quota = intPreferencesKey("download_limit_gib")
    val downloadLimitGiB = store.data.map { it[quota] ?: 0 }
    val offlinePlaylists = store.data.map { it[offlineIds].orEmpty() }

    suspend fun setOffline(id: Long, enabled: Boolean) {
        store.edit {
            val ids = it[offlineIds].orEmpty()
            it[offlineIds] = if (enabled) ids + id.toString() else ids - id.toString()
        }
    }

    suspend fun setDownloadLimit(gib: Int) {
        require(gib >= 0)
        store.edit { it[quota] = gib }
    }

    private object K {
        val theme = stringPreferencesKey("theme")
        val amoled = booleanPreferencesKey("amoled")
        val accent = stringPreferencesKey("accent_color")
        val dynamic = booleanPreferencesKey("dynamic_color")
        val artworkColors = booleanPreferencesKey("artwork_colors")
        val language = stringPreferencesKey("language")
        val qWifi = stringPreferencesKey("quality_wifi")
        val qMobile = stringPreferencesKey("quality_mobile")
        val cache = intPreferencesKey("cache_mb")
        val autoContinue = booleanPreferencesKey("auto_continue")
        val crossfade = intPreferencesKey("crossfade_seconds")
        val leveling = booleanPreferencesKey("volume_leveling")
        val normalization = stringPreferencesKey("normalization")
        val skipSilence = booleanPreferencesKey("skip_silence")
        val pauseOnDisconnect = booleanPreferencesKey("pause_on_disconnect")
        val resumeBt = booleanPreferencesKey("resume_bt")
        val discovery = booleanPreferencesKey("discovery_mode")
        val yt = booleanPreferencesKey("provider_yt")
        val sc = booleanPreferencesKey("provider_sc")
        val au = booleanPreferencesKey("provider_au")
        val ht = booleanPreferencesKey("provider_ht")
        val dlWifi = booleanPreferencesKey("download_wifi_only")
        val ytConsent = booleanPreferencesKey("youtube_consent")
        val radio = booleanPreferencesKey("provider_radio")
        val radioHttp = booleanPreferencesKey("radio_allow_http")
        val mb = booleanPreferencesKey("provider_mb")
        val history = booleanPreferencesKey("history_enabled")
        val diagnostics = booleanPreferencesKey("diagnostics_enabled")
        val buffer = stringPreferencesKey("buffer_profile")
        val country = stringPreferencesKey("content_country")
        val invidious = stringPreferencesKey("invidious_instance")
        val updates = booleanPreferencesKey("check_updates")
        val autoInstall = booleanPreferencesKey("auto_install_updates")
    }

    private inline fun <reified E : Enum<E>> Preferences.enum(key: Preferences.Key<String>, default: E): E =
        this[key]?.let { v -> enumValues<E>().firstOrNull { it.name == v } } ?: default

    val settings: Flow<UserSettings> = store.data.map { p ->
        val d = UserSettings()
        UserSettings(
            themeMode = p.enum(K.theme, d.themeMode),
            amoledBlack = p[K.amoled] ?: d.amoledBlack,
            accent = p.enum(K.accent, d.accent),
            dynamicColor = p[K.dynamic] ?: d.dynamicColor,
            artworkColors = p[K.artworkColors] ?: d.artworkColors,
            languageTag = p[K.language] ?: d.languageTag,
            qualityWifi = p.enum(K.qWifi, d.qualityWifi),
            qualityMobile = p.enum(K.qMobile, d.qualityMobile),
            cacheSizeMb = p[K.cache] ?: d.cacheSizeMb,
            autoContinueQueue = p[K.autoContinue] ?: d.autoContinueQueue,
            crossfadeSeconds = p[K.crossfade] ?: d.crossfadeSeconds,
            volumeLeveling = p[K.leveling] ?: d.volumeLeveling,
            normalization = p.enum(K.normalization, d.normalization),
            skipSilence = p[K.skipSilence] ?: d.skipSilence,
            pauseOnDisconnect = p[K.pauseOnDisconnect] ?: d.pauseOnDisconnect,
            resumeOnBluetooth = p[K.resumeBt] ?: d.resumeOnBluetooth,
            discoveryMode = p[K.discovery] ?: d.discoveryMode,
            youtubeProviderEnabled = p[K.yt] ?: d.youtubeProviderEnabled,
            soundcloudProviderEnabled = p[K.sc] ?: d.soundcloudProviderEnabled,
            audiusProviderEnabled = p[K.au] ?: d.audiusProviderEnabled,
            hearthisProviderEnabled = p[K.ht] ?: d.hearthisProviderEnabled,
            downloadWifiOnly = p[K.dlWifi] ?: d.downloadWifiOnly,
            youtubeConsent = p[K.ytConsent] ?: d.youtubeConsent,
            radioProviderEnabled = p[K.radio] ?: d.radioProviderEnabled,
            radioAllowHttp = p[K.radioHttp] ?: d.radioAllowHttp,
            musicbrainzEnabled = p[K.mb] ?: d.musicbrainzEnabled,
            historyEnabled = p[K.history] ?: d.historyEnabled,
            diagnosticsEnabled = p[K.diagnostics] ?: d.diagnosticsEnabled,
            bufferProfile = p.enum(K.buffer, d.bufferProfile),
            contentCountry = p[K.country] ?: d.contentCountry,
            invidiousInstance = p[K.invidious] ?: d.invidiousInstance,
            checkUpdates = p[K.updates] ?: d.checkUpdates,
            autoInstallUpdates = p[K.autoInstall] ?: d.autoInstallUpdates,
        )
    }

    suspend fun current(): UserSettings = settings.first()

    suspend fun setThemeMode(v: ThemeMode) { store.edit { it[K.theme] = v.name } }
    suspend fun setAmoled(v: Boolean) { store.edit { it[K.amoled] = v } }
    suspend fun setAccent(v: app.musicflow.core.model.AccentColor) { store.edit { it[K.accent] = v.name } }
    suspend fun setDynamicColor(v: Boolean) { store.edit { it[K.dynamic] = v } }
    suspend fun setArtworkColors(v: Boolean) { store.edit { it[K.artworkColors] = v } }
    suspend fun setLanguage(tag: String) { store.edit { it[K.language] = tag } }
    suspend fun setQualityWifi(v: AudioQuality) { store.edit { it[K.qWifi] = v.name } }
    suspend fun setQualityMobile(v: AudioQuality) { store.edit { it[K.qMobile] = v.name } }
    suspend fun setCacheSizeMb(v: Int) { store.edit { it[K.cache] = v.coerceIn(64, 4096) } }
    suspend fun setAutoContinue(v: Boolean) { store.edit { it[K.autoContinue] = v } }
    suspend fun setCrossfadeSeconds(v: Int) { store.edit { it[K.crossfade] = v.coerceIn(0, MAX_CROSSFADE) } }
    suspend fun setNormalization(v: app.musicflow.core.model.NormalizationLevel) { store.edit { it[K.normalization] = v.name } }
    suspend fun setCheckUpdates(v: Boolean) { store.edit { it[K.updates] = v } }
    suspend fun setAutoInstallUpdates(v: Boolean) { store.edit { it[K.autoInstall] = v } }
    suspend fun setVolumeLeveling(v: Boolean) { store.edit { it[K.leveling] = v } }
    suspend fun setSkipSilence(v: Boolean) { store.edit { it[K.skipSilence] = v } }
    suspend fun setPauseOnDisconnect(v: Boolean) { store.edit { it[K.pauseOnDisconnect] = v } }
    suspend fun setResumeOnBluetooth(v: Boolean) { store.edit { it[K.resumeBt] = v } }
    suspend fun setDiscoveryMode(v: Boolean) { store.edit { it[K.discovery] = v } }
    suspend fun setYouTubeEnabled(v: Boolean) { store.edit { it[K.yt] = v } }
    suspend fun setSoundCloudEnabled(v: Boolean) { store.edit { it[K.sc] = v } }
    suspend fun setAudiusEnabled(v: Boolean) { store.edit { it[K.au] = v } }
    suspend fun setHearThisEnabled(v: Boolean) { store.edit { it[K.ht] = v } }
    suspend fun setDownloadWifiOnly(v: Boolean) { store.edit { it[K.dlWifi] = v } }
    suspend fun setYouTubeConsent(v: Boolean) { store.edit { it[K.ytConsent] = v } }
    suspend fun setRadioEnabled(v: Boolean) { store.edit { it[K.radio] = v } }
    suspend fun setRadioAllowHttp(v: Boolean) { store.edit { it[K.radioHttp] = v } }
    suspend fun setMusicBrainzEnabled(v: Boolean) { store.edit { it[K.mb] = v } }
    suspend fun setHistoryEnabled(v: Boolean) { store.edit { it[K.history] = v } }
    suspend fun setDiagnosticsEnabled(v: Boolean) { store.edit { it[K.diagnostics] = v } }
    suspend fun setBufferProfile(v: BufferProfile) { store.edit { it[K.buffer] = v.name } }
    /** Stores [v] as an HTTPS origin ("https://host"), or clears it; returns what was stored. */
    suspend fun setInvidiousInstance(v: String): String {
        val origin = invidiousOrigin(v)
        store.edit { if (origin.isEmpty()) it.remove(K.invidious) else it[K.invidious] = origin }
        return origin
    }

    suspend fun setContentCountry(v: String) { store.edit { it[K.country] = v.uppercase().take(2) } }

    companion object {
        const val MAX_CROSSFADE = 12
    }
}
