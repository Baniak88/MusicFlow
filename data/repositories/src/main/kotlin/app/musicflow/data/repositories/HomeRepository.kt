package app.musicflow.data.repositories

import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.database.MusicFlowDatabase
import app.musicflow.core.model.Album
import app.musicflow.core.model.Artist
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.PlaylistSummary
import app.musicflow.core.model.SearchFilter
import app.musicflow.core.model.Track
import app.musicflow.core.common.TextMatching
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.util.Calendar
import javax.inject.Inject
import javax.inject.Singleton

/** A personalised mix built from one seed artist. */
@kotlinx.serialization.Serializable
data class Mix(val title: String, val seedArtist: String, val artworkUrl: String?, val tracks: List<Track>)

@kotlinx.serialization.Serializable
data class OnlineHome(
    val quickPicks: List<Track> = emptyList(),
    val mixes: List<Mix> = emptyList(),
    val recommendedAlbums: List<Album> = emptyList(),
    val trending: List<Track> = emptyList(),
    /** New albums/EPs/singles of the artists you listen to, for [newReleasesPeriod]. */
    val newReleases: List<Album> = emptyList(),
    val newReleasesPeriod: NewReleases.Period = NewReleases.Period.NONE,
    /** YouTube refused its mixes for lack of cookie consent: Home suggests the setting. */
    val mixesNeedConsent: Boolean = false,
    val discover: List<Track> = emptyList(),
    val suggestedArtists: List<Artist> = emptyList(),
    @kotlinx.serialization.Transient val failures: List<Throwable> = emptyList(),
    /** When this was built (epoch ms); shown from the cache until a fresh one arrives. */
    val builtAt: Long = 0,
) {
    val isEmpty: Boolean get() = quickPicks.isEmpty() && mixes.isEmpty() && trending.isEmpty() && discover.isEmpty()
}

/**
 * Builds the online parts of Home from real provider data, personalised with the local
 * listening profile. Every section is fetched independently; a failing section is omitted
 * rather than failing the whole screen.
 */
@Singleton
class HomeRepository @Inject constructor(
    @dagger.hilt.android.qualifiers.ApplicationContext private val context: android.content.Context,
    private val db: MusicFlowDatabase,
    private val catalog: CatalogRepository,
    private val settings: SettingsRepository,
    private val diagnostics: DiagnosticsLog,
) {
    private val engine = RecommendationEngine()
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
    private val cacheFile get() = java.io.File(context.filesDir, "home_cache.json")

    /** The last Home that was built, for an instant start (null when none or unreadable). */
    suspend fun cached(): OnlineHome? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        runCatching { cacheFile.takeIf { it.exists() }?.readText()?.let { json.decodeFromString(OnlineHome.serializer(), it) } }
            .getOrNull()?.takeIf { !it.isEmpty }
    }

    private suspend fun saveCache(home: OnlineHome) = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (home.isEmpty) return@withContext
        runCatching {
            val tmp = java.io.File(context.filesDir, "home_cache.json.tmp")
            tmp.writeText(json.encodeToString(OnlineHome.serializer(), home))
            tmp.renameTo(cacheFile)
        }.onFailure { diagnostics.w("home", "Home not cached: ${it.message}") }
    }
    private val monthMs = 30L * 24 * 3600 * 1000

    suspend fun profile(now: Long = System.currentTimeMillis()): RecommendationEngine.Profile {
        val tracks = db.history().trackStats(now - 6 * monthMs)
        val artists = db.history().artistStats(now - 6 * monthMs)
        val favArtists = db.library().allFavoriteArtists()
        val trackEntities = db.tracks().getAll(tracks.map { it.trackId })
        val genres = trackEntities.mapNotNull { it.genre?.lowercase() }.groupingBy { it }.eachCount()
        return RecommendationEngine.Profile(
            tracks = tracks.associate { it.trackId to RecommendationEngine.TrackSignal(it.plays, it.completions, it.skips, it.lastPlayedAt) },
            artists = artists.associate { TextMatching.normalize(it.artistName) to RecommendationEngine.ArtistSignal(it.plays, it.skips) },
            favoriteTrackIds = db.library().allFavoriteIds().toSet(),
            favoriteArtistKeys = favArtists.map { TextMatching.normalize(it.name) }.toSet(),
            genres = genres,
        )
    }

    /** Seed tracks: most-played and favourite tracks, one per artist. */
    private suspend fun seeds(now: Long, max: Int): List<Track> {
        val stats = db.history().trackStats(now - 3 * monthMs).filter { it.skips * 2 < it.plays }.sortedByDescending { it.plays }
        val ids = (stats.map { it.trackId } + db.library().allFavoriteIds()).distinct()
        return db.tracks().getAll(ids.take(40)).map { it.toModel() }
            .sortedBy { ids.indexOf(it.id.value) }
            .distinctBy { TextMatching.normalize(it.primaryArtist.orEmpty()) }
            .take(max)
    }

    suspend fun load(): OnlineHome = coroutineScope {
        if (!catalog.hasOnlineCatalog()) return@coroutineScope OnlineHome()
        val now = System.currentTimeMillis()
        val year = Calendar.getInstance().get(Calendar.YEAR)
        val discovery = settings.current().discoveryMode
        val profile = profile(now)
        val seeds = seeds(now, 4)
        val failures = mutableListOf<Throwable>()
        fun <T> safe(name: String, r: Result<T>, default: T): T = r.getOrElse {
            diagnostics.w("home", "$name failed: ${it::class.simpleName}: ${it.message}")
            failures += it; default
        }

        val relatedDeferred = seeds.map { seed -> async { seed to runCatching { catalog.related(seed.id, 25) } } }
        val trendingD = async { runCatching { catalog.trending() } }
        // "New releases": recent releases of the artists you favour and play most (not a generic playlist).
        val newReleasesD = async {
            runCatching {
                val names = (db.library().allFavoriteArtists().map { it.name } +
                    db.history().artistStats(now - 6 * monthMs).sortedByDescending { it.plays }.map { it.artistName })
                    .filter { it.isNotBlank() }.distinctBy { TextMatching.normalize(it) }.take(12)
                catalog.newReleases(names)
            }
        }
        val albumsD = async {
            runCatching {
                val artists = seeds.mapNotNull { it.primaryArtist }.take(3)
                artists.map { a -> async { runCatching { catalog.searchItems(a, SearchFilter.ALBUMS) }.getOrDefault(emptyList()) } }
                    .awaitAll().flatten().filterIsInstance<MediaItemSummary.AlbumItem>().map { it.album }
            }
        }
        val related = relatedDeferred.awaitAll().map { (seed, r) -> seed to safe("related", r, emptyList()) }
        val trending = safe("trending", trendingD.await(), emptyList())

        val allCandidates = related.flatMap { it.second } + trending
        val seedIds = seeds.map { it.id.value }.toSet()
        val quickPicks = engine.recommend(allCandidates, profile, now, year, discovery, limit = 20, excludeIds = seedIds)
        val discover = engine.recommend(
            allCandidates.filter { profile.tracks[it.id.value] == null && engine.artistKey(it) !in profile.artists.keys },
            profile, now, year, discovery = true, limit = 15, familiarShare = 0.0,
            excludeIds = quickPicks.map { it.id.value }.toSet(),
        )
        val mixes = related.filter { it.second.size >= 5 }.map { (seed, tracks) ->
            Mix(
                title = seed.primaryArtist ?: seed.title,
                seedArtist = seed.primaryArtist.orEmpty(),
                // A mix never shows a blank tile: the seed's artwork, else its first song's.
                artworkUrl = seed.artworkUrl ?: tracks.firstNotNullOfOrNull { it.artworkUrl },
                tracks = listOf(seed) + engine.recommend(tracks, profile, now, year, discovery, limit = 30, excludeIds = setOf(seed.id.value)),
            )
        }
        // Names on related tracks carry no picture: open each artist's page for its photo. Uploader
        // accounts without an artist page or picture (e.g. fan channels) are left out.
        val suggestedArtists = allCandidates
            .mapNotNull { t -> t.artists.firstOrNull()?.let { a -> a.id?.let { Artist(MediaId(it), a.name, null) } } }
            .filter { TextMatching.normalize(it.name) !in profile.favoriteArtistKeys }
            .filterNot { it.name.endsWith("VEVO", ignoreCase = true) } // video channels, not the artist's page
            // Each candidate costs an artist-page request: eight are enough for the shelf of ten.
            .distinctBy { it.id }.take(8)
            .map { a -> async { kotlinx.coroutines.withTimeoutOrNull(8_000) { runCatching { catalog.artist(a.id) }.getOrNull() } } }
            .awaitAll().filterNotNull()
            // An artist has releases on their page; personal and fan channels have none.
            .filter { page -> page.isArtist && page.artist.artworkUrl != null && (page.albums.isNotEmpty() || page.singles.isNotEmpty()) }
            .map { it.artist }
            .distinctBy { TextMatching.normalize(it.name) }
            .take(10)

        OnlineHome(
            mixesNeedConsent = catalog.youTubeMixesNeedConsent(),
            builtAt = now,
            quickPicks = quickPicks,
            mixes = mixes,
            recommendedAlbums = safe("albums", albumsD.await(), emptyList()).distinctBy { it.id }.take(12),
            trending = trending.take(20),
            newReleases = safe("newReleases", newReleasesD.await().map { it.albums }, emptyList()).take(15),
            newReleasesPeriod = newReleasesD.await().getOrNull()?.period ?: NewReleases.Period.NONE,
            discover = discover,
            suggestedArtists = suggestedArtists,
            failures = failures,
        ).also { saveCache(it) }
    }
}
