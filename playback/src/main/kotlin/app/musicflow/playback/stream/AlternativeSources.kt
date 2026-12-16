package app.musicflow.playback.stream

import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.ProviderIds
import app.musicflow.core.model.ResolvedStream
import app.musicflow.core.model.SearchFilter
import app.musicflow.core.model.Track
import app.musicflow.data.providers.local.LocalMusicProvider
import app.musicflow.data.providers.registry.ProviderRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.first
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Smart fallback: the same recording from another source when a track's own source refuses it.
 * Accepted only for a reliable title/artist/duration match ([StreamRepository.isReliableAlternative]);
 * diagnostics name the source used. Used by playback and by downloads.
 *
 * Order: an on-device copy; another upload of the song on YouTube Music (e.g. the artist's
 * "Topic" audio, rarely age-restricted when the music video is; skipped after a bot check,
 * which refuses the whole IP); SoundCloud; Audius.
 */
@Singleton
class AlternativeSources @Inject constructor(
    private val registry: ProviderRegistry,
    private val local: LocalMusicProvider,
    private val diagnostics: DiagnosticsLog,
    private val settings: app.musicflow.data.repositories.SettingsRepository,
) {
    /**
     * @param singleFile only sources whose audio is one file (downloads cannot save HLS segments);
     *   also skips on-device copies, which need no download.
     */
    suspend fun find(track: Track, error: ProviderError, quality: AudioQuality, singleFile: Boolean = false): ResolvedStream? =
        withTimeoutOrNull(TOTAL_MS) {
            (if (singleFile) null else onDevice(track)) ?: online(track, error, quality, singleFile)
        }

    private suspend fun onDevice(track: Track): ResolvedStream? = runCatching {
        if (track.id.providerId == ProviderIds.LOCAL || !local.hasPermission()) return null
        val match = local.scan().firstOrNull { StreamRepository.isReliableAlternative(track, it) } ?: return null
        local.resolve(match.id, AudioQuality.BEST)
    }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    private suspend fun online(track: Track, error: ProviderError, quality: AudioQuality, singleFile: Boolean): ResolvedStream? {
        if (track.id.providerId !in FALLBACK_FOR) return null // radio, local files and links have no equivalent
        val query = listOfNotNull(track.primaryArtist, track.title).joinToString(" ").trim()
        if (query.isEmpty()) return null
        val ipBlocked = error is ProviderError.RateLimited && error.botCheck
        val sources = buildList {
            if (!ipBlocked) add(ProviderIds.YOUTUBE_MUSIC)
            if (!singleFile) add(ProviderIds.SOUNDCLOUD) // HLS only
            add(ProviderIds.AUDIUS)
        }
        val preferred = settings.fallbackFor(track.id.value).first()
        for (sourceId in sources.sortedByDescending { it == preferred }) {
            if (!registry.isEnabled(sourceId)) continue
            if (sourceId == track.id.providerId && sourceId != ProviderIds.YOUTUBE_MUSIC) continue
            val source = registry.byId(sourceId) ?: continue
            val stream = runCatching {
                withTimeoutOrNull(PER_SOURCE_MS) {
                    val candidates = source.search?.search(query, SearchFilter.SONGS, null)?.items.orEmpty()
                        .filterIsInstance<MediaItemSummary.TrackItem>().map { it.track }.take(10)
                        .filter { it.id != track.id && StreamRepository.isReliableAlternative(track, it) }
                    // A matching upload can be restricted too: try the next one.
                    candidates.take(3).firstNotNullOfOrNull { match ->
                        runCatching { source.streams?.resolve(match.id, quality) }
                            .onFailure { if (it is CancellationException) throw it }
                            .getOrNull()
                            ?.takeIf { !singleFile || (!it.isHls && !it.isLive) }
                            ?.also { diagnostics.w("stream", "Fallback: ${track.id} plays from ${source.displayName} (${match.id}) after: ${error.message}") }
                    }
                }
            }.onFailure { if (it is CancellationException) throw it }.getOrNull()
            if (stream != null) return stream
        }
        diagnostics.i("stream", "No reliable alternative for ${track.id} (${track.title})")
        return null
    }

    companion object {
        /** Within the player's 45 s resolver limit (else the error would look like a network drop). */
        const val TOTAL_MS = 36_000L
        const val PER_SOURCE_MS = 12_000L
        private val FALLBACK_FOR = setOf(ProviderIds.YOUTUBE_MUSIC, ProviderIds.MUSICBRAINZ, ProviderIds.SOUNDCLOUD, ProviderIds.AUDIUS)
    }
}
