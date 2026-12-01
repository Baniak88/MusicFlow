package app.musicflow.data.repositories

import app.musicflow.core.model.Album
import app.musicflow.core.model.Artist
import app.musicflow.core.model.ArtistRef
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.Track
import com.google.common.truth.Truth.assertThat
import kotlinx.serialization.json.Json
import org.junit.Test

/** The cached Home (shown at start before the fresh one) survives a save and load. */
class HomeCacheTest {
    @Test fun roundTrip() {
        val t = Track(MediaId("yt:a"), "Song", listOf(ArtistRef("yt:UC1", "Artist")), durationMs = 200_000, artworkUrl = "https://x/a.jpg")
        val home = OnlineHome(
            quickPicks = listOf(t),
            mixes = listOf(Mix("Artist", "Artist", null, listOf(t))),
            recommendedAlbums = listOf(Album(MediaId("yt:al"), "Album")),
            trending = listOf(t),
            newReleases = listOf(Album(MediaId("mbrg:1"), "New", releaseDate = "2026-11-28")), newReleasesPeriod = NewReleases.Period.WEEK,
            discover = listOf(t),
            suggestedArtists = listOf(Artist(MediaId("yt:UC1"), "Artist", "https://x/p.jpg")),
            failures = listOf(RuntimeException("not saved")),
            builtAt = 42,
        )
        val json = Json { ignoreUnknownKeys = true }
        val back = json.decodeFromString(OnlineHome.serializer(), json.encodeToString(OnlineHome.serializer(), home))
        assertThat(back).isEqualTo(home.copy(failures = emptyList()))
        assertThat(OnlineHome().isEmpty).isTrue()
        assertThat(back.isEmpty).isFalse()
    }
}
