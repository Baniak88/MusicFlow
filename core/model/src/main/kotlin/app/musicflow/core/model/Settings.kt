package app.musicflow.core.model

enum class ThemeMode { SYSTEM, DARK, LIGHT }

/** Accent colour of the app (buttons, selection, progress), chosen in Settings → Appearance. */
enum class AccentColor(val argb: Long) {
    GREEN(0xFF22C55E),
    VIOLET(0xFFA855F7),
    BLUE(0xFF3B82F6),
    ORANGE(0xFFF97316),
    PINK(0xFFEC4899),
    RED(0xFFEF4444),
}

enum class RepeatMode { OFF, ALL, ONE }

data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.DARK,
    val amoledBlack: Boolean = false,
    val accent: AccentColor = AccentColor.GREEN,
    val dynamicColor: Boolean = false,
    val artworkColors: Boolean = true,
    /** BCP-47 language tag, empty = follow system. */
    val languageTag: String = "",
    val qualityWifi: AudioQuality = AudioQuality.BEST,
    val qualityMobile: AudioQuality = AudioQuality.BEST,
    val cacheSizeMb: Int = 512,
    /** Downloads wait for an unmetered network (Wi-Fi). */
    val downloadWifiOnly: Boolean = false,
    val autoContinueQueue: Boolean = true,
    /** Overlap between consecutive tracks, 0 = off (gapless). */
    val crossfadeSeconds: Int = 0,
    val volumeLeveling: Boolean = false,
    /** Per-track loudness normalisation target (Spotify-like levels). */
    val normalization: NormalizationLevel = NormalizationLevel.NORMAL,
    val skipSilence: Boolean = false,
    val pauseOnDisconnect: Boolean = true,
    val resumeOnBluetooth: Boolean = false,
    val discoveryMode: Boolean = false,
    val youtubeProviderEnabled: Boolean = true,
    /** Send YouTube's cookie-consent answer (needed in the EU for YouTube Music mixes). Off unless the user turns it on. */
    val youtubeConsent: Boolean = false,
    val soundcloudProviderEnabled: Boolean = true,
    val audiusProviderEnabled: Boolean = true,
    val hearthisProviderEnabled: Boolean = true,
    val radioProviderEnabled: Boolean = true,
    /** Also play radio stations that only stream over unencrypted HTTP. */
    val radioAllowHttp: Boolean = true,
    val musicbrainzEnabled: Boolean = true,
    val historyEnabled: Boolean = true,
    val diagnosticsEnabled: Boolean = true,
    val bufferProfile: BufferProfile = BufferProfile.BALANCED,
    val contentCountry: String = "",
    /**
     * HTTPS address of an Invidious server chosen by the user (empty = off). When YouTube refuses
     * this network (bot check), the same video is played through that server.
     */
    val invidiousInstance: String = "",
    /** Periodically check GitHub Releases for a newer version (no account, no identifiers). */
    val checkUpdates: Boolean = true,
    /** Download, verify and install newer builds in the background (Android may ask once). */
    val autoInstallUpdates: Boolean = true,
)

/** Configurable buffering; larger buffers survive network drops better at the cost of RAM/data. */
enum class BufferProfile(val minBufferMs: Int, val maxBufferMs: Int) {
    LOW(15_000, 30_000),
    BALANCED(30_000, 90_000),
    LARGE(60_000, 240_000),
}

/** Loudness normalisation targets, matching the levels Spotify offers. */
enum class NormalizationLevel(val targetLufs: Float?) {
    OFF(null),
    QUIET(-19f),
    NORMAL(-14f),
    LOUD(-11f),
}
