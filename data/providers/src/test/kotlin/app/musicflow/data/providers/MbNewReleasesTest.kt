package app.musicflow.data.providers

import app.musicflow.core.common.DiagnosticsLog
import app.musicflow.data.providers.musicbrainz.MusicBrainzProvider
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Test

/** "New releases": recent albums/singles of the user's artists, from MusicBrainz release dates. */
class MbNewReleasesTest {
    @Test fun recentReleasesOfTheGivenArtistsOnly() = runBlocking {
        MockWebServer().use { s ->
            s.enqueue(MockResponse().setBody("""{"count":4,"release-groups":[
              {"id":"a","title":"Nowa płyta","primary-type":"Album","first-release-date":"2026-11-28","artist-credit":[{"name":"Coma","artist":{"id":"c1","name":"Coma"}}]},
              {"id":"b","title":"Singiel","primary-type":"Single","first-release-date":"2026-11-30","artist-credit":[{"name":"T.Love","artist":{"id":"t1","name":"T.Love"}}]},
              {"id":"c","title":"Inny zespół","primary-type":"Album","first-release-date":"2026-11-29","artist-credit":[{"name":"Comatose","artist":{"id":"x","name":"Comatose"}}]},
              {"id":"d","title":"Tylko rok","primary-type":"Album","first-release-date":"2026","artist-credit":[{"name":"Coma","artist":{"id":"c1","name":"Coma"}}]}
            ]}"""))
            val p = MusicBrainzProvider(OkHttpClient(), DiagnosticsLog(), null, "UA", s.url("/ws/2/"), minIntervalMs = 0, clock = { 0L })
            val albums = p.newReleases(listOf("Coma", "T.Love", "Say \"hi\""), "2026-11-01", "2026-12-01")
            // Newest first; other artists with a similar name and undated releases are left out.
            assertThat(albums.map { it.title }).containsExactly("Singiel", "Nowa płyta").inOrder()
            assertThat(albums.first().releaseDate).isEqualTo("2026-11-30")
            assertThat(albums.first().artworkUrl).contains("coverartarchive.org/release-group/b/")
            val q = s.takeRequest().requestUrl!!.queryParameter("query")!!
            assertThat(q).contains("artistname:\"Coma\"")
            assertThat(q).contains("artistname:\"Say hi\"") // quotes removed: no query injection
            assertThat(q).contains("firstreleasedate:[2026-11-01 TO 2026-12-01]")
            assertThat(q).contains("NOT secondarytype:(compilation")
        }
        Unit
    }

    @Test fun sameRequestIsAnsweredFromMemory() = runBlocking {
        MockWebServer().use { s ->
            s.enqueue(MockResponse().setBody("""{"count":0,"artists":[]}"""))
            val p = MusicBrainzProvider(OkHttpClient(), DiagnosticsLog(), null, "UA", s.url("/ws/2/"), minIntervalMs = 0, clock = { 0L })
            p.search("maxx", app.musicflow.core.model.SearchFilter.ARTISTS)
            p.search("maxx", app.musicflow.core.model.SearchFilter.ARTISTS) // e.g. back to the same filter
            assertThat(s.requestCount).isEqualTo(1)
        }
        Unit
    }
}
