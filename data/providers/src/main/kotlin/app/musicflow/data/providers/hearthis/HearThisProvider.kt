package app.musicflow.data.providers.hearthis

import app.musicflow.core.common.defaultClassify
import app.musicflow.core.model.Album
import app.musicflow.core.model.Artist
import app.musicflow.core.model.ArtistPage
import app.musicflow.core.model.ArtistRef
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.CollectionPage
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.ProviderIds
import app.musicflow.core.model.ResolvedStream
import app.musicflow.core.model.SearchFilter
import app.musicflow.core.model.SearchPage
import app.musicflow.core.model.Track
import app.musicflow.data.providers.api.MetadataProvider
import app.musicflow.data.providers.api.MusicProvider
import app.musicflow.data.providers.api.PlaylistProvider
import app.musicflow.data.providers.api.SearchProvider
import app.musicflow.data.providers.api.StreamResolver
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * [hearthis.at](https://hearthis.at/api/): DJ mixes, sets, podcasts and tracks uploaded by their
 * authors. Uses its documented public read API without an account; requests carry a User-Agent
 * naming the app and version, as the documentation asks.
 */
class HearThisProvider(
    private val client: OkHttpClient,
    private val userAgent: String,
    private val base: HttpUrl = "https://api-v2.hearthis.at/".toHttpUrl(),
) : MusicProvider, SearchProvider, MetadataProvider, PlaylistProvider, StreamResolver {

    override val id = HearThisIds.TRACK
    override val displayName = "hearthis.at"
    override val isExperimental = false
    override val isSearchSource = true
    override val ownedPrefixes = setOf(HearThisIds.TRACK, HearThisIds.USER, HearThisIds.SET)

    override val search: SearchProvider get() = this
    override val metadata: MetadataProvider get() = this
    override val playlists: PlaylistProvider get() = this
    override val streams: StreamResolver get() = this

    /** [path] always ends with a slash: the API redirects other addresses. */
    private suspend fun get(path: String, query: Map<String, String> = emptyMap()): JsonElement = withContext(Dispatchers.IO) {
        val url = base.newBuilder().addPathSegments(path).apply { query.forEach { (k, v) -> addQueryParameter(k, v) } }.build()
        val request = Request.Builder().url(url).header("User-Agent", userAgent).header("Accept", "application/json").build()
        val text = try {
            client.newCall(request).execute().use { r ->
                when {
                    r.code == 429 -> throw ProviderError.RateLimited("hearthis.at rate limit")
                    r.code == 404 || r.code == 410 -> throw ProviderError.Unavailable("Not found on hearthis.at")
                    !r.isSuccessful -> throw IOException("hearthis.at HTTP ${r.code}")
                }
                r.body?.string().orEmpty()
            }
        } catch (e: ProviderError) {
            throw e
        } catch (c: kotlinx.coroutines.CancellationException) {
            throw c
        } catch (t: Throwable) {
            throw defaultClassify(t)
        }
        HearThisParser.data(text)
    }

    private suspend fun getObject(path: String) =
        get(path) as? JsonObject ?: throw ProviderError.Unavailable("Not found on hearthis.at")

    override suspend fun search(query: String, filter: SearchFilter, pageToken: String?): SearchPage {
        val q = query.trim()
        val page = pageToken?.toIntOrNull() ?: 1
        val type = when (filter) {
            SearchFilter.SONGS, SearchFilter.ALL -> "tracks"
            SearchFilter.ARTISTS -> "user"
            SearchFilter.ALBUMS, SearchFilter.PLAYLISTS -> "playlists"
        }
        val found = get("search/", mapOf("type" to type, "t" to q, "page" to "$page", "count" to "$PAGE_SIZE"))
        val items: List<MediaItemSummary> = when (type) {
            "tracks" -> HearThisParser.tracks(found).map { MediaItemSummary.TrackItem(it) }
            "user" -> HearThisParser.users(found).map { MediaItemSummary.ArtistItem(it) }
            else -> HearThisParser.sets(found).map { MediaItemSummary.AlbumItem(it) }
        }
        // Counted before filtering: a full page can hold entries that are left out.
        val more = (found as? JsonArray).orEmpty().size >= PAGE_SIZE
        return SearchPage(q, filter, items, if (more) "${page + 1}" else null)
    }

    override suspend fun suggestions(query: String): List<String> = emptyList()

    override suspend fun track(id: MediaId): Track =
        HearThisParser.track(getObject("${id.key}/")) ?: throw ProviderError.Unavailable("This hearthis.at track cannot be played")

    override suspend fun album(id: MediaId, pageToken: String?): CollectionPage = coroutineScope {
        val page = pageToken?.toIntOrNull() ?: 1
        // The set's id alone selects it; the API accepts any name in the author part of the address.
        val info = async { HearThisParser.set(getObject("x/set/${id.key}/info/")) }
        val found = get("set/${id.key}/", mapOf("per_page" to "$SET_PAGE", "page" to "$page"))
        val set = info.await() ?: throw ProviderError.Unavailable("Set not found on hearthis.at")
        // A page can hold fewer entries than asked for (hidden tracks), so go by the set's size.
        val more = (found as? JsonArray).orEmpty().isNotEmpty() && page * SET_PAGE < (set.trackCount ?: 0)
        CollectionPage(
            title = set.title, subtitle = set.artistLine.ifEmpty { null }, artworkUrl = set.artworkUrl,
            tracks = HearThisParser.tracks(found), nextPageToken = if (more) "${page + 1}" else null,
        )
    }

    override suspend fun playlist(id: MediaId, pageToken: String?): CollectionPage = album(id, pageToken)
    override fun parsePlaylistUrl(url: String): MediaId? = HearThisIds.setFromUrl(url)
    override fun parseTrackUrl(url: String): MediaId? = HearThisIds.trackFromUrl(url)

    override suspend fun artist(id: MediaId): ArtistPage = coroutineScope {
        val user = async { HearThisParser.user(getObject("${id.key}/")) }
        val tracks = async { HearThisParser.tracks(get("${id.key}/", mapOf("type" to "tracks", "page" to "1", "count" to "50"))) }
        val sets = async { HearThisParser.sets(get("${id.key}/", mapOf("type" to "playlists", "page" to "1", "count" to "20"))) }
        ArtistPage(
            artist = user.await() ?: throw ProviderError.Unavailable("Profile not found on hearthis.at"),
            topTracks = tracks.await(), albums = sets.await(), singles = emptyList(),
        )
    }

    override fun canResolve(id: MediaId) = id.providerId == HearThisIds.TRACK

    /** The stream address carries a signature, so it is read from the track right before playing. */
    override suspend fun resolve(id: MediaId, quality: AudioQuality): ResolvedStream {
        val o = getObject("${id.key}/")
        if (HearThisParser.isForFansOnly(o)) {
            throw ProviderError.Restricted(ProviderError.Restricted.Reason.PAID, "Only for the author's paying fans on hearthis.at")
        }
        val url = HearThisParser.streamUrl(o) ?: throw ProviderError.Unavailable("This hearthis.at track cannot be played")
        return ResolvedStream(
            mediaId = id,
            url = url,
            mimeType = null, // not stated by the API; the player detects the format
            codec = null,
            bitrateKbps = HearThisParser.bitrateKbps(o),
            sampleRateHz = null,
            expiresAtMillis = null,
            isLossless = false,
            requestHeaders = mapOf("User-Agent" to userAgent),
            cacheKey = "hearthis:${id.key}",
        )
    }

    private companion object {
        const val PAGE_SIZE = 20
        const val SET_PAGE = 100 // the API's maximum
    }
}

/** MediaIds: `ht:<user>/<track>`, `htu:<user>`, `hts:<set>` (the permalinks hearthis.at uses). */
object HearThisIds {
    const val TRACK = ProviderIds.HEARTHIS
    const val USER = "htu"
    const val SET = "hts"

    /** First path segments of hearthis.at pages that are not profiles. */
    private val PAGES = setOf("set", "api", "api-v2", "categories", "category", "genre", "groups", "group", "search", "events", "popular", "feed", "oauth", "settings", "embed")

    private fun segments(url: String): List<String>? {
        val u = url.trim().toHttpUrlOrNull() ?: return null
        if (u.host != "hearthis.at" && u.host != "www.hearthis.at") return null
        return u.pathSegments.filter { it.isNotEmpty() }
    }

    fun trackFromUrl(url: String): MediaId? =
        segments(url)?.takeIf { it.size == 2 && it[0] !in PAGES && it[1] != "set" }?.let { MediaId.of(TRACK, "${it[0]}/${it[1]}") }

    fun setFromUrl(url: String): MediaId? =
        segments(url)?.takeIf { it.size == 2 && it[0] == "set" && SET_ID.matches(it[1]) }?.let { MediaId.of(SET, it[1]) }

    /** `<set id>-<user id>`. */
    val SET_ID = Regex("""\d+-\d+""")
}

/** Pure parsing of hearthis.at API responses, unit-tested. Numbers often arrive as strings. */
object HearThisParser {
    private val json = Json { ignoreUnknownKeys = true }

    /** The response, or an empty list for "no results" (HTTP 200 with `success: false`). */
    fun data(text: String): JsonElement {
        val e = try {
            json.parseToJsonElement(text)
        } catch (e: Exception) {
            throw ProviderError.Parsing("hearthis.at response format changed: ${e.message}", e)
        }
        // A web page or other plain text is read as one bare value.
        if (e is JsonPrimitive) throw ProviderError.Parsing("hearthis.at response format changed: not a list or object")
        return if (e is JsonObject && e.str("success") == "false") JsonArray(emptyList()) else e
    }

    private fun JsonObject.str(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf { it.isNotEmpty() }
    private fun JsonObject.isSet(key: String) = str(key).let { it != null && it != "0" && it != "false" }
    private fun JsonObject.https(vararg keys: String) = keys.firstNotNullOfOrNull { k -> str(k)?.takeIf { it.startsWith("https://") } }

    private fun list(e: JsonElement) = (e as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }

    private fun author(o: JsonObject): List<ArtistRef> {
        val user = o["user"] as? JsonObject ?: return emptyList()
        return listOfNotNull(user.str("username")?.let { ArtistRef(user.str("permalink")?.let { p -> MediaId.of(HearThisIds.USER, p).value }, it) })
    }

    fun tracks(e: JsonElement): List<Track> = list(e).mapNotNull(::track)

    /** A playable track, or null (live broadcast, only for paying fans, no stream or address). */
    fun track(o: JsonObject): Track? {
        val user = (o["user"] as? JsonObject)?.str("permalink") ?: return null
        val permalink = o.str("permalink") ?: return null
        if (isForFansOnly(o) || streamUrl(o) == null) return null
        return Track(
            id = MediaId.of(HearThisIds.TRACK, "$user/$permalink"),
            title = o.str("title") ?: return null,
            artists = author(o),
            durationMs = o.str("duration")?.toLongOrNull()?.takeIf { it > 0 }?.times(1000L),
            artworkUrl = o.https("artwork_url_retina", "artwork_url", "thumb"),
            genre = o.str("genre"),
        )
    }

    fun isForFansOnly(o: JsonObject) = o.isSet("fan_exclusive_play")

    fun streamUrl(o: JsonObject): String? = if (o.isSet("is_live")) null else o.https("stream_url")

    /** Only a plain bitrate; "original", "lossless" codes and missing values are not shown. */
    fun bitrateKbps(o: JsonObject): Int? = o.str("stream_quality")?.toIntOrNull()?.takeIf { it in 32..320 }

    fun users(e: JsonElement): List<Artist> = list(e).mapNotNull(::user)

    fun user(o: JsonObject): Artist? = Artist(
        id = MediaId.of(HearThisIds.USER, o.str("permalink") ?: return null),
        name = o.str("username") ?: return null,
        artworkUrl = o.https("avatar_url_retina", "avatar_url"),
    )

    fun sets(e: JsonElement): List<Album> = list(e).mapNotNull(::set)

    fun set(o: JsonObject): Album? = Album(
        id = MediaId.of(HearThisIds.SET, o.str("permalink")?.takeIf(HearThisIds.SET_ID::matches) ?: return null),
        title = o.str("title") ?: return null,
        artists = author(o),
        artworkUrl = o.https("artwork_url_retina", "artwork_url", "thumb"),
        trackCount = o.str("track_count")?.toIntOrNull(),
    )
}
