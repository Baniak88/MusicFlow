package app.musicflow.data.repositories

import app.musicflow.core.model.ArtistPage
import app.musicflow.core.model.CollectionPage
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.SearchFilter
import app.musicflow.core.model.Track
import app.musicflow.data.providers.api.tracks
import app.musicflow.data.providers.registry.ProviderRegistry
import javax.inject.Inject
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import javax.inject.Singleton

/** Browsable remote content: albums, artists, public playlists, related tracks. */
@Singleton
class CatalogRepository @Inject constructor(
    private val registry: ProviderRegistry,
    private val library: LibraryRepository,
    private val pictures: ArtistPictures,
) {
    suspend fun collection(id: MediaId, pageToken: String? = null): CollectionPage = registry.callFor(id, "collection") { p ->
        (p.playlists?.playlist(id, pageToken) ?: p.metadata?.album(id, pageToken) ?: throw ProviderError.NotSupported())
    }

    suspend fun artist(id: MediaId): ArtistPage = registry.callFor(id, "artist") { p ->
        p.metadata?.artist(id) ?: throw ProviderError.NotSupported()
    }.let { page -> if (page.artist.artworkUrl == null) page.copy(artist = pictures.fill(page.artist)) else page }

    suspend fun related(seed: MediaId, limit: Int = 25): List<Track> = registry.callFor(seed, "related") { p ->
        p.recommendations?.related(seed, limit) ?: emptyList()
    }

    suspend fun trending(): List<Track> {
        val p = registry.primaryCatalog() ?: return emptyList()
        return registry.call(p, "trending", policy = app.musicflow.core.common.RetryPolicy.None) { it.recommendations?.trending() ?: emptyList() }
    }

    suspend fun searchItems(query: String, filter: SearchFilter): List<MediaItemSummary> {
        val p = registry.primaryCatalog()
            ?: registry.enabled().firstOrNull { it.search != null } // offline: on-device music
            ?: throw ProviderError.NotSupported("No search provider enabled")
        return registry.call(p, "searchItems") { it.search!!.search(query, filter).items }
    }

    suspend fun searchTracks(query: String): List<Track> = searchItems(query, SearchFilter.SONGS).tracks()

    /** Full metadata for a track, preferring the local cache. */
    suspend fun track(id: MediaId): Track = library.cachedTrack(id)
        ?: registry.callFor(id, "track") { p -> p.metadata?.track(id) ?: throw ProviderError.NotSupported() }

    fun hasOnlineCatalog(): Boolean = registry.primaryCatalog() != null

    /** YouTube refused its mixes for lack of cookie consent (EU): recommendations are weaker. */
    fun youTubeMixesNeedConsent(): Boolean =
        enabled<app.musicflow.data.providers.youtube.YouTubeMusicProvider>()?.mixNeedsConsent == true

    /**
     * New releases by [artistNames]: with MusicBrainz on, albums/EPs/singles first released in the
     * last 7 days (30 when the week has fewer than 4), with exact dates. Otherwise this year's
     * albums of those artists on the main catalogue (YouTube Music), which has no exact dates.
     */
    suspend fun newReleases(artistNames: List<String>, today: java.time.LocalDate = java.time.LocalDate.now()): NewReleases {
        if (artistNames.isEmpty()) return NewReleases(emptyList(), NewReleases.Period.NONE)
        val mb = enabled<app.musicflow.data.providers.musicbrainz.MusicBrainzProvider>()
        if (mb != null) {
            val got = runCatching {
                registry.call(mb, "newReleases", policy = app.musicflow.core.common.RetryPolicy.None) { p ->
                    (p as app.musicflow.data.providers.musicbrainz.MusicBrainzProvider).newReleases(artistNames, today.minusDays(30).toString(), today.toString())
                }
            }.getOrNull()
            if (got != null) {
                val week = got.filter { it.releaseDate.orEmpty() >= today.minusDays(7).toString() }
                return if (week.size >= 4) NewReleases(week, NewReleases.Period.WEEK) else NewReleases(got, NewReleases.Period.MONTH)
            }
        }
        val year = today.year
        val albums = kotlinx.coroutines.coroutineScope {
            artistNames.take(5).map { name ->
                async {
                    runCatching { searchItems(name, SearchFilter.ALBUMS) }.getOrDefault(emptyList())
                        .filterIsInstance<app.musicflow.core.model.MediaItemSummary.AlbumItem>().map { it.album }
                        .filter { a -> a.year == year && a.artists.any { app.musicflow.core.common.TextMatching.normalize(it.name) == app.musicflow.core.common.TextMatching.normalize(name) } }
                }
            }.awaitAll().flatten().distinctBy { it.id }
        }
        return NewReleases(albums, if (albums.isEmpty()) NewReleases.Period.NONE else NewReleases.Period.YEAR)
    }

    private inline fun <reified T : app.musicflow.data.providers.api.MusicProvider> enabled(): T? =
        registry.enabled().filterIsInstance<T>().firstOrNull()

    /** Internet radio stations (Radio Browser): popular in [country] (ISO code) or worldwide, or by genre tag. */
    suspend fun radioStations(country: String? = null, tag: String? = null, worldwide: Boolean = false): List<Track> {
        val radio = enabled<app.musicflow.data.providers.radio.RadioBrowserProvider>() ?: throw ProviderError.NotSupported("Radio Browser is turned off")
        return registry.call(radio, "stations") { p ->
            val r = p as app.musicflow.data.providers.radio.RadioBrowserProvider
            when {
                tag == "@brand:sunshine" -> r.brand("sunshine live", listOf("sunshine-live.de", "streamabc.net/sunsl"))
                tag != null && tag.startsWith("@net:") ->
                    r.network(app.musicflow.data.providers.radio.RadioNetwork.of(tag.removePrefix("@net:")) ?: throw ProviderError.NotSupported("Unknown radio network"))
                tag != null -> r.byTag(tag)
                worldwide -> r.top(country = null)
                else -> r.top(country = country ?: java.util.Locale.getDefault().country.takeIf { it.length == 2 })
            }
        }
    }

    /**
     * MusicBrainz facts for an artist page from another source (matched by exact name only).
     * Null when MusicBrainz is off, has no confident match, or the page is MusicBrainz's own.
     */
    suspend fun artistFacts(artist: app.musicflow.core.model.Artist): app.musicflow.data.providers.musicbrainz.ArtistFacts? {
        if (artist.id.providerId == app.musicflow.data.providers.musicbrainz.MbIds.ARTIST) return null
        val mb = enabled<app.musicflow.data.providers.musicbrainz.MusicBrainzProvider>() ?: return null
        return runCatching {
            registry.call(mb, "facts", policy = app.musicflow.core.common.RetryPolicy.None) { (it as app.musicflow.data.providers.musicbrainz.MusicBrainzProvider).factsFor(artist.name) }
        }.getOrNull()
    }
}

/** New releases and the period they cover (shown in the section title). */
@kotlinx.serialization.Serializable
data class NewReleases(val albums: List<app.musicflow.core.model.Album>, val period: Period) {
    enum class Period { WEEK, MONTH, YEAR, NONE }
}
