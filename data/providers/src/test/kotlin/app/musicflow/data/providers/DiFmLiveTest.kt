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
        val s = list.first()
        val urls = networks.streamUrls(s)
        println("streams: $urls")
        assertThat(urls).isNotEmpty()
        val url = urls.firstOrNull { it.startsWith("https://") } ?: urls.first()
        client.newCall(Request.Builder().url(url).header("User-Agent", RadioNetworks.BROWSER_UA).build()).execute().use { r ->
            println("audio: HTTP ${r.code} ${r.header("Content-Type")} icy-br=${r.header("icy-br")} from ${r.request.url}")
            assertThat(r.code).isEqualTo(200)
            val b = ByteArray(4096); val n = r.body!!.byteStream().read(b)
            assertThat(n).isGreaterThan(0)
        }
        println("now playing: ${runCatching { networks.nowPlaying(s) }}")
    }
}
