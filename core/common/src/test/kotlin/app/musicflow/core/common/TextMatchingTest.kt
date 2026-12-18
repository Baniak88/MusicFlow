package app.musicflow.core.common

import app.musicflow.core.model.AlbumRef
import app.musicflow.core.model.ArtistRef
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.Track
import com.google.common.truth.Truth.assertThat
import org.junit.Test

class TextMatchingTest {
    @Test fun normalizeStripsDecorationsCaseAndDiacritics() {
        assertThat(TextMatching.normalize("Café Déjà Vu (Official Video)")).isEqualTo("cafe deja vu")
        assertThat(TextMatching.normalize("Song Title [Lyrics] feat. Someone")).isEqualTo("song title")
    }

    @Test fun trackKeyIgnoresFeaturedArtists() {
        assertThat(TextMatching.trackKey("Levels (Radio Edit)", "Avicii, Etta"))
            .isNotEqualTo(TextMatching.trackKey("Levels", "Avicii"))
        assertThat(TextMatching.trackKey("Levels (Official Audio)", "Avicii & Someone"))
            .isEqualTo(TextMatching.trackKey("levels", "AVICII"))
    }

    @Test fun trackSearchCombinesArtistAlbumAndTitle() {
        val song = Track(MediaId("local:1"), "Światło", listOf(ArtistRef(null, "Łukasz")), AlbumRef(null, "Noc"))
        assertThat(TextMatching.trackFilter("noc swiatlo lukasz")(song)).isTrue()
        assertThat(TextMatching.trackFilter("noc swiatlo")(song.copy(album = null))).isFalse()
    }

    @Test fun librarySearchMatchesPolishLettersAndPreservesVersionNames() {
        val matches = TextMatching.libraryFilter("  lodz   REMIX  ")
        assertThat(matches("Remix – Łódź feat. Michał")).isTrue()
        assertThat(matches("Łódź (Official Audio)")).isFalse()
        assertThat(TextMatching.libraryFilter("zolc")("Żółć")).isTrue()
        assertThat(TextMatching.libraryFilter("♪")("Track")).isFalse()
    }

    @Test fun levenshteinDistance() {
        assertThat(TextMatching.levenshtein("kitten", "sitting")).isEqualTo(3)
        assertThat(TextMatching.levenshtein("", "abc")).isEqualTo(3)
    }

    @Test fun reliableMatchRequiresTitleArtistAndDuration() {
        assertThat(TextMatching.isReliableMatch("Strobe", "deadmau5", 600_000, "Strobe (Official Audio)", "deadmau5", 602_000)).isTrue()
        assertThat(TextMatching.isReliableMatch("Strobe", "deadmau5", 600_000, "Strobe", "deadmau5", 200_000)).isFalse()
        assertThat(TextMatching.isReliableMatch("Strobe", "deadmau5", null, "Ghosts n Stuff", "deadmau5", null)).isFalse()
        assertThat(TextMatching.isReliableMatch("Strobe", "deadmau5", null, "Strobe", "Tiesto", null)).isFalse()
    }

    @Test fun fallbackRejectsOtherRecordingsAndPartialArtistNames() {
        val song = "A Long Song Title That Can Hide A Small Difference"
        for (version in listOf("Live", "Remix", "Official Acoustic", "Radio Edit", "Cover")) {
            assertThat(TextMatching.isReliableMatch(song, "AB", null, "$song ($version)", "AB", null)).isFalse()
        }
        assertThat(TextMatching.isReliableMatch(song, "Ann", null, song, "Joanne", null)).isFalse()
        assertThat(TextMatching.isReliableMatch("---", "AB", null, "...", "AB", null)).isFalse()
    }

    @Test fun explicitSongIsNotReplacedByItsCleanEdit() {
        for (edit in listOf("Clean", "Clean Version", "Censored")) {
            assertThat(TextMatching.isReliableMatch("Lose Yourself", "Eminem", 326_000, "Lose Yourself ($edit)", "Eminem", 326_000)).isFalse()
        }
        assertThat(TextMatching.isReliableMatch("Lose Yourself (Explicit)", "Eminem", 326_000, "Lose Yourself", "Eminem - Topic", 327_000)).isTrue()
        assertThat(TextMatching.isReliableMatch("Clean", "Taylor Swift", 271_000, "Clean", "Taylor Swift", 271_000)).isTrue()
    }
}
