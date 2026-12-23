package app.musicflow.data.providers

import app.musicflow.core.model.AudioQuality
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.SearchFilter
import app.musicflow.data.providers.api.tracks
import app.musicflow.data.providers.hearthis.HearThisProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import java.util.concurrent.TimeUnit

/** Hits the real hearthis.at API. Opt-in: `-PliveTests=true --tests '*HearThisLive*'` (CI: "Provider live tests"). */
class HearThisLiveTest {
    private val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).build()
    private val provider = HearThisProvider(client, "MusicFlow/live-test")

    @Before fun onlyWhenEnabled() = assumeTrue(System.getProperty("musicflow.liveTests") == "true")

    @Test fun searchProfileAndSet() = runBlocking {
        val page = provider.search("disco polo", SearchFilter.SONGS, null)
        println("tracks: " + page.items.tracks().take(5).map { "${it.id} / ${it.title} / ${it.durationMs}" })
        assertThat(page.items).isNotEmpty()
        val more = provider.search("disco polo", SearchFilter.SONGS, page.nextPageToken!!)
        assertThat(more.items.map { it.id }).isNotEqualTo(page.items.map { it.id })

        val first = page.items.tracks().first()
        assertThat(provider.track(first.id).title).isEqualTo(first.title)
        val artist = provider.artist(MediaId(first.artists.first().id!!))
        println("profile: ${artist.artist.name} tracks=${artist.topTracks.size} sets=${artist.albums.size}")
        assertThat(artist.topTracks).isNotEmpty()

        val set = provider.search("house", SearchFilter.PLAYLISTS, null).items.first()
        val content = provider.album(set.id)
        println("set: ${set.id} / ${content.title} / ${content.tracks.size} / next=${content.nextPageToken}")
        assertThat(content.title).isEqualTo(set.title)
        assertThat(content.tracks).isNotEmpty()
        assertThat(provider.search("zzqqxxnothing", SearchFilter.SONGS, null).items).isEmpty()
    }

    @Test fun streamServesAudio() = runBlocking {
        val first = provider.search("house", SearchFilter.SONGS, null).items.tracks().first()
        val stream = provider.resolve(first.id, AudioQuality.BEST)
        client.newCall(Request.Builder().url(stream.url).header("User-Agent", "MusicFlow/live-test").header("Range", "bytes=0-4095").build()).execute().use { r ->
            println("audio: HTTP ${r.code} ${r.header("Content-Type")} ${r.header("Content-Range")} from ${r.request.url.host}")
            assertThat(r.code).isAnyOf(200, 206)
            val b = r.body!!.source().readByteArray(12)
            println("magic: " + b.joinToString(" ") { "%02x".format(it) })
            val head = String(b, Charsets.ISO_8859_1)
            val sync = (b[0].toInt() and 0xFF) == 0xFF && (b[1].toInt() and 0xE0) == 0xE0
            assertThat(head.startsWith("ID3") || sync || head.substring(4, 8) == "ftyp" || head.startsWith("OggS") || head.startsWith("fLaC")).isTrue()
        }
    }
}
