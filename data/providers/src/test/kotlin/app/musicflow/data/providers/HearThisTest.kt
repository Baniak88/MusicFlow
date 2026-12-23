package app.musicflow.data.providers

import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.SearchFilter
import app.musicflow.data.providers.hearthis.HearThisIds
import app.musicflow.data.providers.hearthis.HearThisParser
import app.musicflow.data.providers.hearthis.HearThisProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Before
import org.junit.Test

/** hearthis.at, parsed from trimmed responses in the shape of its public v2 API. */
class HearThisTest {
    private val tracksJson = javaClass.getResource("/hearthis/tracks.json")!!.readText()
    private val one = HearThisParser.data(tracksJson).let { it as kotlinx.serialization.json.JsonArray }
    private val server = MockWebServer()
    private lateinit var provider: HearThisProvider

    @Before fun start() { server.start(); provider = HearThisProvider(OkHttpClient(), "MusicFlow/test", server.url("/")) }
    @After fun stop() = server.shutdown()

    @Test fun keepsOnlyPlayableTracks() {
        val tracks = HearThisParser.tracks(one)
        assertThat(tracks.map { it.title }).containsExactly("Club Mix", "No Art").inOrder() // no fans-only, no live
        val t = tracks.first()
        assertThat(t.id).isEqualTo(MediaId("ht:example-dj/club-mix"))
        assertThat(t.artists.first().id).isEqualTo("htu:example-dj")
        assertThat(t.durationMs).isEqualTo(3_635_000)
        assertThat(t.artworkUrl).endsWith("w800.jpg")
        assertThat(tracks[1].artworkUrl).isNull()
    }

    @Test fun searchNamesTheAppAndNoResultsIsEmpty() = runBlocking {
        server.enqueue(MockResponse().setBody(tracksJson))
        server.enqueue(MockResponse().setBody("""{"success":false,"message":"No results found","timestamp":1}"""))
        val page = provider.search(" club mix ", SearchFilter.SONGS, "2")
        assertThat(page.items).hasSize(2)
        assertThat(page.nextPageToken).isNull() // short page: the last one
        val req = server.takeRequest()
        assertThat(req.getHeader("User-Agent")).isEqualTo("MusicFlow/test")
        assertThat(req.requestUrl!!.encodedPath).isEqualTo("/search/")
        assertThat(req.requestUrl!!.queryParameter("t")).isEqualTo("club mix")
        assertThat(req.requestUrl!!.queryParameter("page")).isEqualTo("2")
        assertThat(provider.search("zzz", SearchFilter.SONGS, null).items).isEmpty()
    }

    @Test fun streamIsReadFreshAndHonestAboutQuality() = runBlocking {
        server.enqueue(MockResponse().setBody(one[0].toString()))
        server.enqueue(MockResponse().setBody(one[1].toString()))
        val s = provider.resolve(MediaId("ht:example-dj/club-mix"), AudioQuality.BEST)
        assertThat(server.takeRequest().path).isEqualTo("/example-dj/club-mix/")
        assertThat(s.url).endsWith("/listen/?s=abc")
        assertThat(s.bitrateKbps).isEqualTo(320)
        assertThat(s.isLossless).isFalse()
        assertThat(provider.resolve(MediaId("ht:example-dj/no-art"), AudioQuality.BEST).bitrateKbps).isNull() // "original"
    }

    @Test fun errorsAreClassified() = runBlocking {
        server.enqueue(MockResponse().setBody(one[2].toString()))
        server.enqueue(MockResponse().setResponseCode(410))
        server.enqueue(MockResponse().setResponseCode(429))
        server.enqueue(MockResponse().setBody("<html>"))
        suspend fun error() = runCatching { provider.resolve(MediaId("ht:a/b"), AudioQuality.BEST) }.exceptionOrNull()
        assertThat(error()).isInstanceOf(ProviderError.Restricted::class.java)
        assertThat(error()).isInstanceOf(ProviderError.Unavailable::class.java)
        assertThat(error()).isInstanceOf(ProviderError.RateLimited::class.java)
        assertThat(error()).isInstanceOf(ProviderError.Parsing::class.java)
    }

    @Test fun linksOpenTracksAndSetsOnly() {
        assertThat(HearThisIds.trackFromUrl("https://hearthis.at/example-dj/club-mix/")).isEqualTo(MediaId("ht:example-dj/club-mix"))
        assertThat(HearThisIds.setFromUrl("https://hearthis.at/set/44353-1702678/")).isEqualTo(MediaId("hts:44353-1702678"))
        assertThat(HearThisIds.trackFromUrl("https://hearthis.at/set/44353-1702678/")).isNull()
        assertThat(HearThisIds.trackFromUrl("https://hearthis.at/example-dj/")).isNull()
        assertThat(HearThisIds.trackFromUrl("https://example.com/a/b/")).isNull()
        assertThat(HearThisIds.trackFromUrl("club mix")).isNull()
    }
}
