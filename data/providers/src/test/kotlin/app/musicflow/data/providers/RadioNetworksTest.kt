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

    @Test fun rmfOnNamesAndStationPictures() {
        val list = NetworkParsers.rmfOn("""[{"id": "4", "idname": "rnb", "slug": "rmf-rnb", "name": "RMF R&amp;B"}]""")
        assertThat(list.single().name).isEqualTo("RMF R&B")
        assertThat(list.single().slug).isEqualTo("rmf-rnb")
        // Copy of www.rmfon.pl/stacja/rmf-pobudka saved on 2026-12-01 (head only).
        assertThat(NetworkParsers.rmfLogo(res("rmfon_station_pobudka.html")))
            .isEqualTo("https://static.rmf.pl/portal/stations/covers/rmf-pobudka/20250710155811_rmf-pobudka_600.jpg")
        assertThat(NetworkParsers.rmfLogo("""<meta property="og:image" content="https://evil.example/x.jpg">""")).isNull()
        assertThat(NetworkParsers.rmfLogo("<html></html>")).isNull()
    }

    @Test fun rmfOnPicturesAreFetchedOnceAndRemembered() = runBlocking {
        val cache = java.io.File.createTempFile("rmf", ".json").apply { delete() }
        var pages = 0
        val c = OkHttpClient.Builder().addInterceptor(Interceptor { chain ->
            val url = chain.request().url
            val body = when {
                url.encodedPath == "/json/stations.txt" -> res("rmfon_stations.json")
                url.encodedPath.startsWith("/stacja/") -> { pages++; res("rmfon_station_pobudka.html") }
                else -> null
            }
            Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1).code(if (body == null) 404 else 200).message("x")
                .body((body ?: "").toResponseBody("text/html".toMediaType())).build()
        }).build()
        val list = RadioNetworks(c, DiagnosticsLog(), logoCacheFile = cache).stations(RadioNetwork.RMF_ON)
        assertThat(list.map { it.logoUrl }.toSet()).containsExactly("https://static.rmf.pl/portal/stations/covers/rmf-pobudka/20250710155811_rmf-pobudka_600.jpg")
        assertThat(pages).isEqualTo(4)
        // A new process reads them from the cache file: no page is fetched again.
        val again = RadioNetworks(c, DiagnosticsLog(), logoCacheFile = cache).stations(RadioNetwork.RMF_ON)
        assertThat(again.first().logoUrl).startsWith("https://static.rmf.pl/")
        assertThat(pages).isEqualTo(4)
        cache.delete()
        Unit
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
            else -> null
        }
        Response.Builder().request(chain.request()).protocol(Protocol.HTTP_1_1)
            .code(if (body == null) 404 else 200).message("x")
            .body((body ?: "").toResponseBody("text/plain".toMediaType())).build()
    }).build()

    @Test fun openFmBackupKeepsIdentityAndRejectsNamesakes() = runBlocking {
        val directory = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            assertThat(req.url.queryParameter("countrycode")).isEqualTo("PL")
            val body = """[
                {"stationuuid":"1","name":"Kiss FM","countrycode":"UK","url":"https://kissfm.pl/foreign"},
                {"stationuuid":"2","name":"Kiss FM","countrycode":"PL","url":"https://kissfm.pl.example.com/a"},
                {"stationuuid":"3","name":"Meloradio Kielce","countrycode":"PL","url":"https://meloradio.pl/kielce"},
                {"stationuuid":"4","name":"Meloradio","countrycode":"PL","url":"http://meloradio.pl/plain"},
                {"stationuuid":"5","name":"Meloradio","countrycode":"PL","url":"https://meloradio.pl/broken","lastcheckok":0},
                {"stationuuid":"6","name":"Meloradio","countrycode":"PL","url":"https://stream.eurozet.pl/melo"},
                {"stationuuid":"7","name":"KISS FM","countrycode":"PL","url_resolved":"https://kissfm.pl/live"}
            ]"""
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(body.toResponseBody("application/json".toMediaType())).build()
        }.build()
        val provider = RadioBrowserProvider(directory, DiagnosticsLog())
        val id = MediaId("radio:hls/net/openfm/1")
        val backup = provider.openFmBackup(id, "Meloradio")!!
        assertThat(backup.mediaId).isEqualTo(id)
        assertThat(backup.url).isEqualTo("https://stream.eurozet.pl/melo")
        assertThat(backup.isHls).isFalse()
        assertThat(backup.isLive).isTrue()
        assertThat(provider.openFmBackup(id, "Radio Kiss FM")?.url).isEqualTo("https://kissfm.pl/live")
        assertThat(provider.openFmBackup(id, "Radio Kiss FM Hits")).isNull()
        assertThat(provider.openFmBackup(MediaId("radio:uuid"), "Meloradio")).isNull()
    }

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
