package app.musicflow.playback.stream

import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.common.TextMatching
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.ProviderIds
import app.musicflow.core.model.ResolvedStream
import app.musicflow.core.model.SearchFilter
import app.musicflow.core.model.Track
import app.musicflow.data.providers.local.LocalMusicProvider
import app.musicflow.data.providers.registry.ProviderRegistry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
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
 * which refuses the whole IP); SoundCloud; Audius;
 * hearthis.at (playback only).
 *
 * A match found after a restriction of the track itself (age, region, paid) is remembered
 * per track ([remembered]), so later plays and downloads go straight to it.
 */
@Singleton
class AlternativeSources @Inject constructor(
    private val registry: ProviderRegistry,
    private val local: LocalMusicProvider,
    private val diagnostics: DiagnosticsLog,
    private val settings: app.musicflow.data.repositories.SettingsRepository,
    private val invidious: app.musicflow.data.providers.invidious.InvidiousStreams,
) {
    /**
     * @param singleFile only sources whose audio is one file (downloads cannot save HLS segments);
     *   also skips on-device copies, which need no download.
     */
    suspend fun find(track: Track, error: ProviderError, quality: AudioQuality, singleFile: Boolean = false): ResolvedStream? =
        withTimeoutOrNull(TOTAL_MS) {
            (if (singleFile) null else onDevice(track)) ?: viaInvidious(track, error, quality) ?: online(track, error, quality, singleFile)
        }

    /**
     * The remembered replacement of [id], resolved without asking [id]'s own source again.
     * Forgotten when it fails for good; null when there is none or its source is switched off.
     */
    suspend fun remembered(id: MediaId, quality: AudioQuality, singleFile: Boolean = false): ResolvedStream? {
        val alt = MediaId.parseOrNull(settings.alternativeFor(id.value).first()) ?: return null
        if (alt == id || !registry.isEnabled(alt.providerId)) return null
        val source = registry.byId(alt.providerId)?.streams ?: return null
        return try {
            source.resolve(alt, quality)
                .takeIf { !singleFile || (!it.isHls && !it.isLive) }
                ?.also { diagnostics.i("stream", "Remembered alternative: $id plays from $alt") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderError) {
            if (!e.isTransient) {
                settings.setAlternative(id.value, null)
                diagnostics.w("stream", "Remembered alternative $alt for $id no longer plays: ${e.message}")
            }
            null
        } catch (e: Exception) {
            null
        }
    }

    /**
     * YouTube refused this network (bot check): the very same video through the user's Invidious
     * server, when one is set. No matching needed, and it works for every video the server can play.
     */
    private suspend fun viaInvidious(track: Track, error: ProviderError, quality: AudioQuality): ResolvedStream? {
        if (track.id.providerId != ProviderIds.YOUTUBE_MUSIC) return null
        if (error !is ProviderError.RateLimited || !error.botCheck) return null
        val origin = settings.current().invidiousInstance.ifEmpty { return null }
        return try {
            withTimeoutOrNull(PER_SOURCE_MS) { invidious.resolve(origin, track.id, track.id.key, quality) }
                ?.also { diagnostics.w("stream", "Fallback: ${track.id} plays through Invidious after: ${error.message}") }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ProviderError) {
            diagnostics.w("stream", "Invidious could not play ${track.id}: ${e::class.simpleName}: ${e.message}")
            null
        }
    }

    private suspend fun onDevice(track: Track): ResolvedStream? = runCatching {
        if (track.id.providerId == ProviderIds.LOCAL || !local.hasPermission()) return null
        val match = local.scan().firstOrNull { StreamRepository.isReliableAlternative(track, it) } ?: return null
        local.resolve(match.id, AudioQuality.BEST)
    }.onFailure { if (it is CancellationException) throw it }.getOrNull()

    private suspend fun online(track: Track, error: ProviderError, quality: AudioQuality, singleFile: Boolean): ResolvedStream? {
        if (track.id.providerId !in FALLBACK_FOR) return null // radio, local files and links have no equivalent
        // Music videos are titled "Artist - Song (Official Video)"; the audio release is just "Song"
        // by the artist, and its length can differ from the video's by an intro or outro.
        val song = TextMatching.songTitle(track.title, track.primaryArtist)
        val query = listOfNotNull(song.artist, TextMatching.searchTitle(song.title)).joinToString(" ").trim()
        if (query.isEmpty()) return null
        val tolerance = if (song.isVideo) VIDEO_DURATION_TOLERANCE_MS else 5_000L
        fun matches(c: Track): Boolean {
            if (StreamRepository.isReliableAlternative(track, c)) return true
            val other = TextMatching.songTitle(c.title, c.primaryArtist)
            return TextMatching.isReliableMatch(song.title, song.artist, track.durationMs, other.title, other.artist, c.durationMs, tolerance)
        }
        val ipBlocked = error is ProviderError.RateLimited && error.botCheck
        val sources = buildList {
            if (!ipBlocked) add(ProviderIds.YOUTUBE_MUSIC)
            if (!singleFile) add(ProviderIds.SOUNDCLOUD) // HLS only
            add(ProviderIds.AUDIUS)
            if (!singleFile) add(ProviderIds.HEARTHIS) // not saved: authors decide about downloads there
        }
        val preferred = settings.fallbackFor(track.id.value).first()
        val ordered = sources.sortedByDescending { it == preferred }.filter { sourceId ->
            registry.isEnabled(sourceId) && (sourceId != track.id.providerId || sourceId == ProviderIds.YOUTUBE_MUSIC)
        }.mapNotNull { registry.byId(it) }
        // All sources are asked at once and their candidates resolved at once: the wait is the
        // slowest source's (≤ PER_SOURCE_MS), not their sum. The first source in order that
        // plays wins; the others are cancelled.
        val found = coroutineScope {
            val attempts = ordered.map { source ->
                async {
                    runCatching {
                        withTimeoutOrNull(PER_SOURCE_MS) {
                            val candidates = source.search?.search(query, SearchFilter.SONGS, null)?.items.orEmpty()
                                .filterIsInstance<MediaItemSummary.TrackItem>().map { it.track }.take(10)
                                .filter { it.id != track.id && matches(it) }
                                // The artist's own audio release before other uploads (also often restricted).
                                .sortedBy { if (TextMatching.songTitle(it.title, it.primaryArtist).isVideo) 1 else 0 }
                            // A matching upload can be restricted too: the others are tried alongside.
                            val tries = candidates.take(3).map { match ->
                                async {
                                    runCatching { source.streams?.resolve(match.id, quality) }
                                        .onFailure { if (it is CancellationException) throw it }
                                        .getOrNull()
                                        ?.takeIf { !singleFile || (!it.isHls && !it.isLive) }
                                        ?.let { match to it }
                                }
                            }
                            // The rest is cancelled, or this scope would wait for it until the timeout.
                            tries.firstNotNullOfOrNull { it.await() }.also { tries.forEach { t -> t.cancel() } }
                        }
                    }.onFailure { if (it is CancellationException) throw it }.getOrNull()?.let { (match, stream) -> Triple(source, match, stream) }
                }
            }
            attempts.firstNotNullOfOrNull { it.await() }.also { attempts.forEach { a -> a.cancel() } }
        }
        if (found != null) {
            val (source, match, stream) = found
            diagnostics.w("stream", "Fallback: ${track.id} plays from ${source.displayName} (${match.id}) after: ${error.message}")
            // Only a refusal of this very track (age, region, paid): a bot check, rate limit or
            // "not available" can come from the whole network and pass with time.
            if (error is ProviderError.Restricted) settings.setAlternative(track.id.value, match.id.value)
            return stream
        }
        diagnostics.i("stream", "No reliable alternative for ${track.id} (${track.title})")
        return null
    }

    companion object {
        /** Within the player's 45 s resolver limit (else the error would look like a network drop). */
        const val TOTAL_MS = 36_000L
        const val PER_SOURCE_MS = 12_000L
        /** A music video vs. its audio release: same title, artist and version, length within a minute. */
        const val VIDEO_DURATION_TOLERANCE_MS = 60_000L
        private val FALLBACK_FOR = setOf(ProviderIds.YOUTUBE_MUSIC, ProviderIds.MUSICBRAINZ, ProviderIds.SOUNDCLOUD, ProviderIds.AUDIUS, ProviderIds.HEARTHIS)
    }
}
