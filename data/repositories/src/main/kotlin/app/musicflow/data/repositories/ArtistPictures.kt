package app.musicflow.data.repositories

import app.musicflow.core.common.TextMatching
import app.musicflow.core.model.Artist
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.SearchFilter
import app.musicflow.data.providers.registry.ProviderRegistry
import app.musicflow.data.providers.youtube.YouTubeMusicProvider
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Pictures for artists whose source has none (MusicBrainz keeps no images): the photo of the
 * artist with exactly the same name on YouTube Music, when YouTube Music is on. No new service is
 * contacted. Answers, including "none found", are remembered for the session.
 */
@Singleton
class ArtistPictures @Inject constructor(private val registry: ProviderRegistry) {
    private val cache = ConcurrentHashMap<String, Optional>()
    private data class Optional(val url: String?)

    suspend fun find(name: String): String? {
        val key = TextMatching.normalize(name)
        if (key.isEmpty()) return null
        cache[key]?.let { return it.url }
        val yt = registry.enabled().filterIsInstance<YouTubeMusicProvider>().firstOrNull() ?: return null
        val url = withTimeoutOrNull(6_000) {
            runCatching {
                yt.search(name, SearchFilter.ARTISTS, null).items.filterIsInstance<MediaItemSummary.ArtistItem>().map { it.artist }
                    .firstOrNull { TextMatching.normalize(it.name) == key && it.artworkUrl != null }?.artworkUrl
            }.getOrNull()
        }
        cache[key] = Optional(url)
        return url
    }

    suspend fun fill(artist: Artist): Artist = if (artist.artworkUrl != null) artist else artist.copy(artworkUrl = find(artist.name))

    /** Adds pictures to the first [max] artists without one (in parallel). */
    suspend fun fill(items: List<MediaItemSummary>, max: Int = 4): List<MediaItemSummary> = coroutineScope {
        val missing = items.filterIsInstance<MediaItemSummary.ArtistItem>().filter { it.artist.artworkUrl == null }.take(max)
        if (missing.isEmpty()) return@coroutineScope items
        val found = missing.map { a -> async { a.artist.id to find(a.artist.name) } }.awaitAll().toMap()
        items.map { item ->
            if (item is MediaItemSummary.ArtistItem && item.artist.artworkUrl == null && found[item.artist.id] != null) {
                MediaItemSummary.ArtistItem(item.artist.copy(artworkUrl = found[item.artist.id]))
            } else item
        }
    }
}
