package app.musicflow.data.providers

import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.ProviderError
import app.musicflow.data.providers.invidious.InvidiousParser
import com.google.common.truth.Truth.assertThat
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.Test

class InvidiousParserTest {
    private val base = "https://inv.example.org".toHttpUrl()
    private val response = """
        {"lengthSeconds": 215, "adaptiveFormats": [
          {"type": "video/mp4; codecs=\"avc1.4d401f\"", "url": "https://inv.example.org/videoplayback?itag=135", "itag": "135", "bitrate": "1000000"},
          {"type": "audio/mp4; codecs=\"mp4a.40.2\"", "url": "/videoplayback?itag=140&expire=1766000000", "itag": "140", "bitrate": "129000", "clen": "3480000", "encoding": "aac", "audioSampleRate": 44100, "audioChannels": 2},
          {"type": "audio/webm; codecs=\"opus\"", "url": "https://inv.example.org/videoplayback?itag=251", "itag": "251", "bitrate": "158000", "encoding": "opus", "audioSampleRate": 48000, "audioChannels": 2},
          {"type": "audio/webm; codecs=\"opus\"", "url": "https://inv.example.org/videoplayback?itag=249", "itag": "249", "bitrate": "52000", "audioSampleRate": "48000"},
          {"type": "audio/webm; codecs=\"opus\"", "url": "http://insecure.example.org/videoplayback?itag=250", "itag": "250", "bitrate": "70000"}
        ]}
    """.trimIndent()

    @Test fun keepsHttpsAudioOnlyAndResolvesRelativeAddresses() {
        val formats = InvidiousParser.audioFormats(response, base)
        assertThat(formats.map { it.itag }).containsExactly("140", "251", "249")
        val aac = formats.first { it.itag == "140" }
        assertThat(aac.url).isEqualTo("https://inv.example.org/videoplayback?itag=140&expire=1766000000")
        assertThat(aac.codec).isEqualTo("aac")
        assertThat(aac.bitrateKbps).isEqualTo(129)
        assertThat(aac.contentLength).isEqualTo(3_480_000)
        assertThat(aac.expiresAtMillis).isEqualTo(1_766_000_000_000)
        assertThat(formats.first { it.itag == "249" }.codec).isEqualTo("opus")
        assertThat(formats.first { it.itag == "249" }.sampleRateHz).isEqualTo(48_000)
    }

    @Test fun qualityPicksHighestWithinCap() {
        val formats = InvidiousParser.audioFormats(response, base)
        assertThat(InvidiousParser.choose(formats, AudioQuality.BEST)!!.itag).isEqualTo("251")
        assertThat(InvidiousParser.choose(formats, AudioQuality.STANDARD)!!.itag).isEqualTo("249")
        assertThat(InvidiousParser.choose(formats, AudioQuality.DATA_SAVER)!!.itag).isEqualTo("249")
        assertThat(InvidiousParser.choose(emptyList(), AudioQuality.BEST)).isNull()
    }

    @Test fun serverErrorsUseTheProviderTaxonomy() {
        val bot = InvidiousParser.error(500, """{"error":"Sign in to confirm you're not a bot"}""")
        assertThat((bot as ProviderError.RateLimited).botCheck).isTrue()
        assertThat(InvidiousParser.error(500, """{"error":"This video may be inappropriate for some users."}""")).isInstanceOf(ProviderError.Restricted::class.java)
        assertThat(InvidiousParser.error(429, "")).isInstanceOf(ProviderError.RateLimited::class.java)
        assertThat(InvidiousParser.error(502, "<html>")).isInstanceOf(ProviderError.Network::class.java)
        val inBody = runCatching { InvidiousParser.audioFormats("""{"error":"Video unavailable"}""", base) }.exceptionOrNull()
        assertThat(inBody).isInstanceOf(ProviderError.Unavailable::class.java)
        assertThat(runCatching { InvidiousParser.audioFormats("<html>", base) }.exceptionOrNull()).isInstanceOf(ProviderError.Parsing::class.java)
    }
}
