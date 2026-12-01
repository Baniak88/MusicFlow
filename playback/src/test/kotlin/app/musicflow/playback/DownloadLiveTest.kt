package app.musicflow.playback

import androidx.test.core.app.ApplicationProvider
import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaItemSummary
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.SearchFilter
import app.musicflow.data.providers.api.MusicProvider
import app.musicflow.data.providers.audius.AudiusProvider
import app.musicflow.data.providers.youtube.YouTubeMusicProvider
import app.musicflow.playback.download.DownloadProgress
import app.musicflow.playback.download.TrackDownloads
import app.musicflow.playback.stream.PlaybackDataSources
import app.musicflow.playback.stream.StreamRepository
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Downloads real tracks with the app's downloader and transport. Opt-in:
 * `./gradlew :playback:testDebugUnitTest -PliveTests=true --tests '*DownloadLive*'` (CI: "Provider live tests").
 */
@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadLiveTest {
    @get:Rule val tmp = TemporaryFolder()
    private val client = OkHttpClient.Builder().readTimeout(60, TimeUnit.SECONDS).build()

    @Before fun onlyWhenEnabled() = assumeTrue(System.getProperty("musicflow.liveTests") == "true")

    private fun downloader(provider: MusicProvider) = TrackDownloads(
        dir = tmp.root, client = client,
        resolve = { id, q -> provider.streams!!.resolve(id, q) },
        quality = { AudioQuality.HIGH },
        diagnostics = DiagnosticsLog(), scope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
        openSource = {
            PlaybackDataSources.factory(
                ApplicationProvider.getApplicationContext(), client, null,
                StreamRepository({ _, _ -> throw ProviderError.NotSupported() }, { AudioQuality.HIGH }, DiagnosticsLog()),
            ).createDataSource()
        },
    )

    private fun run(provider: MusicProvider, query: String): File = runBlocking {
        val track = provider.search!!.search(query, SearchFilter.SONGS, null).items
            .filterIsInstance<MediaItemSummary.TrackItem>().first().track
        println("downloading ${track.id} ${track.title} / ${track.artistLine}")
        val d = downloader(provider)
        d.download(listOf(track))
        val end = withTimeout(240_000) { d.state.first { it.done.isNotEmpty() || it.pending.values.any { p -> p is DownloadProgress.Failed } } }
        (end.pending.values.firstOrNull() as? DownloadProgress.Failed)?.let { throw it.error }
        val saved = end.done.values.single()
        val file = File(tmp.root, saved.file)
        val head = file.inputStream().use { s -> ByteArray(12).also { s.read(it) } }
        println("saved ${saved.file} ${saved.bytes} bytes codec=${saved.codec} ${saved.bitrateKbps} kbps mime=${saved.mimeType} loudness=${saved.loudnessLufs} magic=" + head.joinToString(" ") { "%02x".format(it) })
        assertThat(saved.bytes).isGreaterThan(200_000)
        assertThat(file.length()).isEqualTo(saved.bytes)
        assertThat(d.localStream(saved.track.id)!!.url).startsWith("file:")
        file
    }

    private fun isAudio(f: File): Boolean {
        val b = f.inputStream().use { s -> ByteArray(12).also { s.read(it) } }
        val ascii = String(b, Charsets.ISO_8859_1)
        val ebml = b[0] == 0x1A.toByte() && b[1] == 0x45.toByte() && b[2] == 0xDF.toByte() && b[3] == 0xA3.toByte()
        val mpegSync = (b[0].toInt() and 0xFF) == 0xFF && (b[1].toInt() and 0xE0) == 0xE0
        return ebml || ascii.startsWith("ID3") || mpegSync || ascii.substring(4, 8) == "ftyp" || ascii.startsWith("OggS") || ascii.startsWith("fLaC")
    }

    @Test fun audiusTrackIsSavedWhole() {
        assertThat(isAudio(run(AudiusProvider(client, DiagnosticsLog()), "electronic"))).isTrue()
    }

    @Test fun youTubeTrackIsSavedWhole() {
        val f = try {
            run(YouTubeMusicProvider(client, DiagnosticsLog()), "Daft Punk Get Lucky")
        } catch (e: Exception) {
            // Data-centre IPs (CI) get YouTube's sign-in check or an HTML page instead of the API.
            val blocked = e is ProviderError.RateLimited || e.message.orEmpty().contains("Got HTML document")
            if (!blocked) throw e
            println("inconclusive: YouTube refuses this IP (${e.message})"); assumeTrue(false); return
        }
        assertThat(isAudio(f)).isTrue()
    }
}
