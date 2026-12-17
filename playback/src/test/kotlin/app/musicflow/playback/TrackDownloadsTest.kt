package app.musicflow.playback

import androidx.media3.datasource.okhttp.OkHttpDataSource
import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.ProviderError
import app.musicflow.core.model.ResolvedStream
import app.musicflow.core.model.Track
import app.musicflow.playback.download.DownloadProgress
import app.musicflow.playback.download.DownloadQuotaExceeded
import app.musicflow.playback.download.TrackDownloads
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okio.Buffer
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
@RunWith(RobolectricTestRunner::class)
class TrackDownloadsTest {
    @get:Rule val tmp = TemporaryFolder()
    private val server = MockWebServer()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val audio = ByteArray(700_000) { (it % 251).toByte() }
    private val client = OkHttpClient()
    private var resolves = 0

    @After fun tearDown() { scope.cancel(); server.shutdown() }

    private fun downloads(
        limit: Long = 0, dir: File = tmp.root, failWith: ProviderError? = null, alternativeUrl: String? = null,
        awaitNetwork: suspend (() -> Unit) -> Unit = { }, onWork: () -> Unit = { },
    ): TrackDownloads {
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest) = when (request.path) {
                "/audio.webm" -> MockResponse().setHeader("Content-Type", "audio/webm").setBody(Buffer().write(audio))
                "/cover.jpg" -> MockResponse().setHeader("Content-Type", "image/jpeg").setBody("jpeg")
                else -> MockResponse().setResponseCode(404)
            }
        }
        val base = server.url("/").toString()
        return TrackDownloads(
            dir = dir, client = client, limitBytes = { limit },
            resolve = { id, _ ->
                resolves++
                failWith?.let { throw it }
                ResolvedStream(id, base + "audio.webm", "audio/webm", "opus", 160, 48_000, null, null, cacheKey = "k", loudnessLufs = -9.5f)
            },
            quality = { AudioQuality.HIGH },
            diagnostics = DiagnosticsLog(), scope = scope,
            openSource = { OkHttpDataSource.Factory(client).createDataSource() },
            awaitNetwork = awaitNetwork, onWork = onWork,
            alternative = { _, _, _ -> alternativeUrl?.let { ResolvedStream(MediaId("yt:topic"), base + it, "audio/webm", "opus", 160, 48_000, null, null, cacheKey = "t") } },
        )
    }

    private val track get() = Track(MediaId("yt:abc"), "Song")

    private fun <T> await(block: suspend () -> T) = runBlocking { withTimeout(15_000) { block() } }

    @Test fun savesTheWholeFileAndPlaysItFromThere() {
        val d = downloads()
        d.download(listOf(track))
        await { d.state.first { it.done.containsKey("yt:abc") } }
        val saved = d.state.value.done.getValue("yt:abc")
        assertThat(saved.bytes).isEqualTo(audio.size.toLong())
        assertThat(File(tmp.root, saved.file).readBytes()).isEqualTo(audio)
        assertThat(saved.file).endsWith(".webm")
        assertThat(d.state.value.pending).isEmpty()

        val local = d.localStream(MediaId("yt:abc"))!!
        assertThat(local.url).startsWith("file:")
        assertThat(local.codec).isEqualTo("opus")
        assertThat(local.loudnessLufs).isEqualTo(-9.5f) // normalisation keeps working offline
        assertThat(local.isLossless).isFalse()

        // Survives a restart (index on disk) and is not downloaded twice.
        val again = downloads()
        assertThat(again.isDownloaded(MediaId("yt:abc"))).isTrue()
        again.download(listOf(track))
        assertThat(again.state.value.pending).isEmpty()
    }

    @Test fun deleteRemovesTheFile() {
        val d = downloads()
        d.download(listOf(track))
        await { d.state.first { it.done.isNotEmpty() } }
        val file = File(tmp.root, d.state.value.done.getValue("yt:abc").file)
        await { d.delete(MediaId("yt:abc")) }
        assertThat(file.exists()).isFalse()
        assertThat(d.localStream(MediaId("yt:abc"))).isNull()
        assertThat(downloads().state.value.done).isEmpty()
    }

    @Test fun limitRejectsOversizedAudioAndCleansPartialFile() {
        val d = downloads(limit = 1024L)
        d.download(listOf(track))
        val state = await { d.state.first { it.pending["yt:abc"] is DownloadProgress.Failed } }
        val failure = state.pending["yt:abc"] as DownloadProgress.Failed
        assertThat(failure.error.cause).isInstanceOf(DownloadQuotaExceeded::class.java)
        assertThat(state.done).isEmpty()
        assertThat(tmp.root.listFiles().orEmpty().any { it.extension == "part" }).isFalse()
    }

    @Test fun failuresAreReportedAndLeaveNoFiles() {
        val d = downloads(failWith = ProviderError.Restricted(ProviderError.Restricted.Reason.GEOGRAPHIC))
        d.download(listOf(track))
        val failed = await { d.state.first { it.pending["yt:abc"] is DownloadProgress.Failed } }
        assertThat((failed.pending["yt:abc"] as DownloadProgress.Failed).error).isInstanceOf(ProviderError.Restricted::class.java)
        assertThat(tmp.root.listFiles().orEmpty().filter { it.name.endsWith(".part") || it.name.endsWith(".webm") }).isEmpty()
    }

    @Test fun fileTypeFromItsSignatureWhenTheSourceGivesNone() {
        fun f(vararg head: Int) = tmp.newFile().apply { writeBytes(head.map { it.toByte() }.toByteArray() + ByteArray(16)) }
        assertThat(TrackDownloads.sniffExtension(f(0x49, 0x44, 0x33, 4))).isEqualTo("mp3")
        assertThat(TrackDownloads.sniffExtension(f(0x1A, 0x45, 0xDF, 0xA3))).isEqualTo("webm")
        assertThat(TrackDownloads.sniffExtension(f(0, 0, 0, 0x20, 'f'.code, 't'.code, 'y'.code, 'p'.code))).isEqualTo("m4a")
        assertThat(TrackDownloads.sniffExtension(f(1, 2, 3, 4))).isEqualTo("audio")
    }

    @Test fun anAgeRestrictedTrackIsSavedFromAnotherUpload() {
        val d = downloads(failWith = ProviderError.Restricted(ProviderError.Restricted.Reason.AGE), alternativeUrl = "audio.webm")
        d.download(listOf(track))
        await { d.state.first { it.done.containsKey("yt:abc") } }
        assertThat(d.state.value.done.getValue("yt:abc").bytes).isEqualTo(audio.size.toLong())
        // Network drops are not "refused": no other source is used for those.
        val n = downloads(dir = tmp.newFolder(), failWith = ProviderError.Network(), alternativeUrl = "audio.webm")
        n.download(listOf(track))
        await { n.state.first { it.pending["yt:abc"] is DownloadProgress.Failed } }
    }

    @Test fun wifiOnlyWaitsThenDownloads() {
        val wifi = kotlinx.coroutines.CompletableDeferred<Unit>()
        var work = 0
        val d = downloads(awaitNetwork = { onWait -> if (!wifi.isCompleted) { onWait(); wifi.await() } }, onWork = { work++ })
        d.download(listOf(track))
        await { d.state.first { it.pending["yt:abc"] == DownloadProgress.WaitingForWifi } }
        assertThat(d.isBusy()).isFalse() // the background service may stop while waiting
        assertThat(work).isEqualTo(1)
        wifi.complete(Unit)
        await { d.state.first { it.done.containsKey("yt:abc") } }
    }

    @Test fun cancelWhileWaitingThenRetrySameTrack() {
        val waiting = kotlinx.coroutines.CompletableDeferred<Unit>()
        var attempts = 0
        val d = downloads(awaitNetwork = { onWait ->
            if (++attempts == 1) { onWait(); waiting.await() }
        })
        assertThat(d.download(listOf(track, track))).isEqualTo(1)
        await { d.state.first { it.pending[track.id.value] == DownloadProgress.WaitingForWifi } }
        assertThat(d.download(listOf(track))).isEqualTo(0)
        d.cancel(track.id)
        assertThat(d.pendingTrack(track.id.value)).isNull()
        d.download(listOf(track))
        await { d.state.first { it.done.size == 1 } }
        assertThat(attempts).isEqualTo(2)
        assertThat(d.state.value.pending).isEmpty()
    }

    @Test fun cancelAllWhileWaitingKeepsSavedSongs() {
        val gate = kotlinx.coroutines.CompletableDeferred<Unit>()
        var first = true
        val d = downloads(awaitNetwork = { onWait ->
            if (first) first = false else { onWait(); gate.await() }
        })
        d.download(listOf(track, track.copy(id = MediaId("yt:b")), track.copy(id = MediaId("yt:c"))))
        await { d.state.first { it.pending["yt:b"] == DownloadProgress.WaitingForWifi } }
        d.cancelAll()
        assertThat(d.state.value.pending).isEmpty()
        assertThat(d.pendingTrack("yt:c")).isNull()
        assertThat(d.localStream(track.id)).isNotNull()
    }

    @Test fun truncatedFileIsNotReusedAfterRestart() {
        val d = downloads()
        d.download(listOf(track))
        val saved = await { d.state.first { it.done.isNotEmpty() } }.done.values.single()
        File(tmp.root, saved.file).writeBytes(byteArrayOf(1))
        assertThat(d.localStream(track.id)).isNull()
        assertThat(downloads().isDownloaded(track.id)).isFalse()
    }

    @Test fun onlySingleFileSourcesCanBeDownloaded() {
        assertThat(TrackDownloads.canDownload(Track(MediaId("yt:a"), "x"))).isTrue()
        assertThat(TrackDownloads.canDownload(Track(MediaId("au:a"), "x"))).isTrue()
        assertThat(TrackDownloads.canDownload(Track(MediaId("radio:abc"), "x"))).isFalse()
        assertThat(TrackDownloads.canDownload(Track(MediaId("sc:soundcloud.com/a/b"), "x"))).isFalse()
        assertThat(TrackDownloads.canDownload(Track(MediaId("local:1"), "x"))).isFalse()
        assertThat(TrackDownloads.canDownload(Track(MediaId("url:https://x/live.m3u8"), "x"))).isFalse()
    }
}
