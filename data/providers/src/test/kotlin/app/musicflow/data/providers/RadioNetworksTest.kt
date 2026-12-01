package app.musicflow.data.providers

import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.SearchFilter
import app.musicflow.data.providers.radio.NetworkParsers
import app.musicflow.data.providers.radio.RadioBrowserProvider
import app.musicflow.data.providers.radio.RadioIds
import app.musicflow.data.providers.radio.RadioNetwork
import app.musicflow.data.providers.radio.RadioNetworks
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Test

/** Open FM / RMF ON / ESKA, parsed from copies of their pages saved on 2026-11-27. */
class RadioNetworksTest {
    private fun res(name: String) = javaClass.getResource("/radio/$name")!!.readText()

    @Test fun openFmSkipsPremiumAndKeepsSiteOrder() {
        val list = NetworkParsers.openFm(res("openfm_home.html"))
        assertThat(list.map { it.name }).containsExactly("Tylko Polskie Przeboje", "Po Polsku", "Ballady Wszech Czasów", "Radio 357").inOrder()
        val first = list.first()
        assertThat(first.id).isEqualTo("3")
        assertThat(first.streamUrl).isEqualTo("https://stream-cdn-1.open.fm/OFM3/ngrp:standard/playlist.m3u8")
        assertThat(first.isHls).isTrue()
        assertThat(first.category).isEqualTo("Top 10")
        assertThat(first.logoUrl).startsWith("https://openfm-upload-api.wphcdn.cloud/")
    }

    @Test fun openFmWithoutDataIsAParsingError() {
        val e = runCatching { NetworkParsers.openFm("<html>changed</html>") }.exceptionOrNull()
        assertThat(e).isInstanceOf(ProviderError.Parsing::class.java)
    }

    @Test fun rmfOnListAndServers() {
        val list = NetworkParsers.rmfOn(res("rmfon_stations.json"))
        assertThat(list.map { it.name }).containsExactly("RMF FM", "RMF MAXX", "RMF Classic", "RADIO RMF24").inOrder()
        assertThat(list.first().streamUrl).isNull()
        assertThat(list.first().logoUrl).isEqualTo("https://www.rmfon.pl/img/z/s5.jpg")
        val urls = NetworkParsers.rmfStreams(res("rmfon_streams_9.xml"))
        assertThat(urls.first()).isEqualTo("https://rs201-krk.rmfstream.pl/rmf_polskie_przeboje") // MP3 128 kbps first
        assertThat(urls).contains("https://rs201-krk.rmfstream.pl/PPRZEBOJE") // AAC as fallback
        assertThat(urls).containsNoDuplicates()
    }

    @Test fun eskaChannels() {
        val list = NetworkParsers.eska(res("eska_player.html"))
        assertThat(list.map { it.name }).containsExactly("Radio ESKA", "ESKA TOY STORY Radio", "ESKA GORĄCA 20", "ESKA’00").inOrder()
        assertThat(list.first().id).isEqualTo("2980-1")
        assertThat(list.first().streamUrl).isEqualTo("https://liveradio.timesa.pl/2980-1.aac/playlist.m3u8")
        assertThat(list.first().logoUrl).startsWith("https://cdn.music.smcloud.net/")
    }

    @Test fun matching() {
        val all = NetworkParsers.openFm(res("openfm_home.html")) + NetworkParsers.rmfOn(res("rmfon_stations.json")) + NetworkParsers.eska(res("eska_player.html"))
        assertThat(NetworkParsers.match("rmf", all).map { it.network }.toSet()).containsExactly(RadioNetwork.RMF_ON)
        assertThat(NetworkParsers.match("RMF FM", all).first().name).isEqualTo("RMF FM")
        assertThat(NetworkParsers.match("openfm", all)).hasSize(4) // the network key itself
        assertThat(NetworkParsers.match("open fm", all)).hasSize(4)
        assertThat(NetworkParsers.match("radio eska", all).map { it.name }).contains("ESKA GORĄCA 20")
        assertThat(NetworkParsers.match("eska gorąca", all).map { it.name }).containsExactly("ESKA GORĄCA 20")
        assertThat(NetworkParsers.match("radio fama kielce", all)).isEmpty()
    }

    @Test fun openFmTokenOnlyForTheSameStream() {
        val base = "https://stream-cdn-1.open.fm/OFM14/ngrp:standard/playlist.m3u8"
        assertThat(NetworkParsers.openFmSigned("""{"url":"$base?t=xyz"}""", base)).isEqualTo("$base?t=xyz")
        for (bad in listOf("""{"url":"https://evil.example/OFM14/ngrp:standard/playlist.m3u8?t=1"}""", """{"url":"https://stream-cdn-1.open.fm/OFM15/ngrp:standard/playlist.m3u8?t=1"}""", """{"oops":1}""")) {
            assertThat(runCatching { NetworkParsers.openFmSigned(bad, base) }.exceptionOrNull()).isInstanceOf(ProviderError.Parsing::class.java)
        }
    }

    @Test fun mediaIdsRoundTrip() {
        val s = NetworkParsers.eska(res("eska_player.html")).first()
        val id = RadioNetworks.mediaId(s)
        assertThat(id.value).isEqualTo("radio:hls/net/eska/2980-1")
        assertThat(RadioIds.isHls(id)).isTrue()
        assertThat(RadioNetworks.parse(id)).isEqualTo(RadioNetwork.ESKA to "2980-1")
        assertThat(RadioNetworks.parse(MediaId("radio:96a5d4f2-0000"))).isNull()
        assertThat(RadioNetworks.toTrack(s).artistLine).isEqualTo("ESKA")
    }

    @Test fun diFmFreeChannelsArtworkAndPlaylist() {
        val list = NetworkParsers.diFm(res("difm_public3.json"))
        assertThat(list.map { it.name }).containsExactly("Trance", "Vocal Trance").inOrder()
        assertThat(list.first().id).isEqualTo("trance")
        assertThat(list.first().streamUrl).isEqualTo("https://listen.di.fm/public3/trance.pls") // fetched over HTTPS
        assertThat(list.first().nowPlayingKey).isEqualTo("1")
        assertThat(list.first().category).isNull()
        val art = NetworkParsers.diFmImages(res("difm_channels.json"))
        assertThat(art["trance"]).isEqualTo("https://cdn-images.audioaddict.com/1/2/trance_sq.png?size=500x500&quality=90")
        assertThat(art).doesNotContainKey("vocaltrance") // not HTTPS
        assertThat(NetworkParsers.playlistUrls(res("difm_trance.pls")))
            .containsExactly("http://pub2.diforfree.org:8000/di_trance_hi", "https://pub8.diforfree.org/di_trance_hi").inOrder()
        assertThat(runCatching { NetworkParsers.diFm("<html>") }.exceptionOrNull()).isInstanceOf(ProviderError.Parsing::class.java)
    }

    /** Serves the saved pages for the networks' hosts and an empty Radio Browser. */
    private val client = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
        val url = chain.request().url
        val body = when {
            url.encodedPath == "/api/user/token" -> """{"url":"https://stream-cdn-1.open.fm/OFM3/ngrp:standard/playlist.m3u8?t=abc123"}"""
            url.host == "open.fm" -> res("openfm_home.html")
            url.host == "player.eska.pl" -> res("eska_player.html")
            url.encodedPath == "/json/stations.txt" -> res("rmfon_stations.json")
            url.encodedPath.startsWith("/stacje/flash_aac_") -> res("rmfon_streams_9.xml")
            url.host.endsWith("radio-browser.info") -> "[]"
            url.host == "listen.di.fm" && url.encodedPath.endsWith(".pls") -> res("difm_trance.pls")
            url.host == "listen.di.fm" -> res("difm_public3.json")
            url.host == "api.audioaddict.com" -> res("difm_channels.json")
            else -> null
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(if (body == null) 404 else 200).message("x")
            .body((body ?: "").toResponseBody("text/plain".toMediaType())).build()
    }).build()

    @Test fun radioSearchAndPlaybackIncludeNetworks() = runBlocking {
        val provider = RadioBrowserProvider(client, DiagnosticsLog(), networks = RadioNetworks(client, DiagnosticsLog()))
        val found = provider.search("rmf fm", SearchFilter.ALL, null).items.filterIsInstance<MediaItemSummary.TrackItem>().map { it.track }
        assertThat(found.first().title).isEqualTo("RMF FM")
        val stream = provider.resolve(found.first().id, AudioQuality.HIGH)
        assertThat(stream.url).isEqualTo("https://rs201-krk.rmfstream.pl/rmf_polskie_przeboje")
        assertThat(stream.isLive).isTrue()
        assertThat(stream.isLossless).isFalse()

        // Open FM: played through a signed address from its token endpoint.
        val openFm = provider.network(RadioNetwork.OPEN_FM).first()
        assertThat(provider.resolve(openFm.id, AudioQuality.HIGH).url).isEqualTo("https://stream-cdn-1.open.fm/OFM3/ngrp:standard/playlist.m3u8?t=abc123")

        val eska = provider.network(RadioNetwork.ESKA)
        assertThat(eska).hasSize(4)
        val hls = provider.resolve(eska.first().id, AudioQuality.HIGH)
        assertThat(hls.isHls).isTrue()
        assertThat(provider.track(eska.first().id).title).isEqualTo("Radio ESKA")

        // DI.FM: free channel, HTTPS server preferred from its playlist, artwork from the channel data.
        val di = provider.network(RadioNetwork.DI_FM)
        assertThat(di.map { it.title }).containsExactly("Trance", "Vocal Trance").inOrder()
        assertThat(di.first().artworkUrl).startsWith("https://cdn-images.audioaddict.com/")
        assertThat(di.first().artistLine).isEqualTo("DI.FM")
        val diStream = provider.resolve(di.first().id, AudioQuality.HIGH)
        assertThat(diStream.url).isEqualTo("https://pub8.diforfree.org/di_trance_hi")
        assertThat(diStream.isLive).isTrue()
    }
}

class RadioNowPlayingTest {
    private fun res(name: String) = javaClass.getResource("/radio/$name")!!.readText()

    @Test fun openFm() {
        val np = NetworkParsers.openFmNowPlaying(res("openfm_playlist.json"), "1")!!
        assertThat(np.title).isNotEmpty()
        assertThat(np.artist).isNotEmpty()
        assertThat(NetworkParsers.openFmNowPlaying(res("openfm_playlist.json"), "999")).isNull()
    }

    @Test fun rmfOnWithCover() {
        val np = NetworkParsers.rmfNowPlaying(res("rmfon_playing.json"), "5")!!
        assertThat(np.title).isEqualTo("Everlasting Love")
        assertThat(np.artist).isEqualTo("Sandra")
        assertThat(np.artworkUrl).isEqualTo("https://i.static.rmf.pl/82/512_512_plyta_5587.jpg")
    }

    @Test fun diFmNewestTrack() {
        val np = NetworkParsers.diFmNowPlaying(res("difm_history.json"))!!
        assertThat(np.title).isEqualTo("Sun & Moon")
        assertThat(np.artist).isEqualTo("Above & Beyond")
        assertThat(np.artworkUrl).isEqualTo("https://cdn-images.audioaddict.com/a/b/cover.jpg")
        assertThat(NetworkParsers.diFmNowPlaying("""[{"type":"advertisement","title":"Ad"}]""")).isNull()
        assertThat(NetworkParsers.diFmNowPlaying("oops")).isNull()
    }

    @Test fun eskaCurrentOrNothing() {
        val np = NetworkParsers.eskaNowPlaying(res("eska_now_2980.json"))!!
        assertThat(np.title).isEqualTo("Daj Mi Znać")
        assertThat(np.artist).isEqualTo("Sobel & Michał Szczygieł")
        assertThat(np.artworkUrl).isNull() // empty image: keep the station logo
        assertThat(NetworkParsers.eskaNowPlaying(res("eska_now_6130.json"))).isNull() // between songs
        assertThat(NetworkParsers.eskaNowPlaying("not json")).isNull()
    }
}

class HttpsUpgradeTest {
    @Test fun brandKeepsOnlyTheBroadcastersOwnStreams() = runBlocking {
        val server = okhttp3.mockwebserver.MockWebServer()
        server.enqueue(okhttp3.mockwebserver.MockResponse().setBody("""[
          {"stationuuid":"a","name":"sunshine live - house","url":"https://stream.sunshine-live.de/house/mp3-192/stream.mp3","url_resolved":"https://sunsl.streamabc.net/sunsl-house-mp3-192-3326799","bitrate":192,"codec":"MP3","clickcount":50},
          {"stationuuid":"b","name":"Sunshine Live - Classics","url":"https://stream.sunshine-live.de/classics/mp3-192/stream.mp3","url_resolved":"","bitrate":192,"codec":"MP3","clickcount":20},
          {"stationuuid":"c","name":"sunshine live (fan relay)","url":"https://relay.example/sunshine.mp3","url_resolved":"https://relay.example/sunshine.mp3","clickcount":999}
        ]"""))
        server.start()
        val provider = RadioBrowserProvider(OkHttpClient(), DiagnosticsLog(), "UA", listOf(server.url("/").toString()))
        val channels = provider.brand("sunshine live", listOf("sunshine-live.de", "streamabc.net/sunsl"))
        assertThat(channels.map { it.title }).containsExactly("sunshine live - house", "Sunshine Live - Classics")
        assertThat(server.takeRequest().requestUrl!!.queryParameter("name")).isEqualTo("sunshine live")
        server.shutdown()
    }

    @Test fun knownHostsAreUpgradedToHttps() {
        assertThat(RadioBrowserProvider.upgradeToHttps("http://stream.sunshine-live.de/house/mp3-192/stream.sunshine-live.de/"))
            .isEqualTo("https://stream.sunshine-live.de/house/mp3-192/stream.sunshine-live.de/")
        assertThat(RadioBrowserProvider.upgradeToHttps("http://other.example/live")).isEqualTo("http://other.example/live")
        assertThat(RadioBrowserProvider.upgradeToHttps("https://stream.sunshine-live.de/x")).isEqualTo("https://stream.sunshine-live.de/x")
    }
}
