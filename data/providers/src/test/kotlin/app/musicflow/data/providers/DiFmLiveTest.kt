package app.musicflow.data.providers

import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.data.providers.radio.RadioNetwork
import app.musicflow.data.providers.radio.RadioNetworks
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * DI.FM's free channels against the real service. Opt-in:
 * `./gradlew :data:providers:testDebugUnitTest -PliveTests=true --tests '*DiFmLive*'` (CI: "Provider live tests").
 */
class DiFmLiveTest {
    private val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private val networks = RadioNetworks(client, DiagnosticsLog())

    @Before fun onlyWhenEnabled() = assumeTrue(System.getProperty("musicflow.liveTests") == "true")

    @Test fun freeChannelsPlayAndSayWhatIsOn() = runBlocking {
        val list = networks.stations(RadioNetwork.DI_FM)
        println("channels: ${list.size} " + list.take(5).map { "${it.id} / ${it.name} / ${it.streamUrl} / ${it.logoUrl} / np=${it.nowPlayingKey}" })
        assertThat(list.size).isGreaterThan(10)
        // Try a few channels and every server their playlists list; report each result.
        var working: String? = null
        for (s in list.take(3)) {
            val urls = networks.streamUrls(s)
            println("streams ${s.id}: $urls")
            assertThat(urls).isNotEmpty()
            for (url in urls) {
                val result = runCatching {
                    client.newCall(Request.Builder().url(url).header("User-Agent", RadioNetworks.BROWSER_UA).build()).execute().use { r ->
                        val n = if (r.isSuccessful) r.body!!.byteStream().read(ByteArray(4096)) else -1
                        "HTTP ${r.code} ${r.header("Content-Type")} icy-br=${r.header("icy-br")} bytes=$n"
                    }
                }
                println("audio $url: ${result.getOrElse { "${it::class.simpleName}: ${it.message}" }}")
                if (result.getOrNull()?.startsWith("HTTP 200") == true && working == null) working = url
            }
        }
        assertThat(working).isNotNull()
        val s = list.first()
        println("now playing: ${runCatching { networks.nowPlaying(s) }}")
    }
}
