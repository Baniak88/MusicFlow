package app.musicflow.data.providers

import com.google.common.truth.Truth.assertThat
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/**
 * DI.FM free streams (pub1.diforfree.org) against the real servers. Opt-in:
 * `./gradlew :data:providers:testDebugUnitTest -PliveTests=true --tests '*DiFmLive*'` (CI: "Provider live tests").
 */
class DiFmLiveTest {
    private val client = OkHttpClient.Builder().readTimeout(20, TimeUnit.SECONDS).connectTimeout(15, TimeUnit.SECONDS).build()

    @Before fun onlyWhenEnabled() = assumeTrue(System.getProperty("musicflow.liveTests") == "true")

    @Test fun freeStreamsAnswer() {
        val urls = listOf("trance", "vocaltrance", "chillout", "deephouse", "handsup").flatMap { k ->
            listOf("http://pub1.diforfree.org:8000/di_${k}_hi", "https://pub1.diforfree.org:8000/di_${k}_hi")
        }
        var ok = 0
        for (url in urls) {
            val result = runCatching {
                client.newCall(Request.Builder().url(url).header("Icy-MetaData", "1").header("User-Agent", "MusicFlow").build()).execute().use { r ->
                    val n = if (r.isSuccessful) r.body!!.byteStream().read(ByteArray(8192)) else -1
                    if (r.isSuccessful && n > 0) ok++
                    "HTTP ${r.code} type=${r.header("Content-Type")} icy-name=${r.header("icy-name")} icy-br=${r.header("icy-br")} " +
                        "icy-url=${r.header("icy-url")} server=${r.header("Server")} icy-metaint=${r.header("icy-metaint")} bytes=$n final=${r.request.url}"
                }
            }
            println("difm $url -> ${result.getOrElse { "${it::class.simpleName}: ${it.message}" }}")
        }
        assertThat(ok).isGreaterThan(0)
    }
}
