package app.musicflow.playback

import com.google.common.truth.Truth.assertThat
import org.junit.Test

class IcyTitleTest {
    @Test fun artistAndTitle() {
        assertThat(IcyTitle.split("Chicane & Ferry Corsten - One Thousand Suns")).isEqualTo("Chicane & Ferry Corsten" to "One Thousand Suns")
        assertThat(IcyTitle.split("Sandra – Everlasting Love")).isEqualTo("Sandra" to "Everlasting Love")
        // Only the first separator splits: titles may contain " - " themselves.
        assertThat(IcyTitle.split("Armin van Buuren - Blah Blah Blah - Extended Mix")).isEqualTo("Armin van Buuren" to "Blah Blah Blah - Extended Mix")
    }

    @Test fun otherTextsStayWhole() {
        assertThat(IcyTitle.split("TranceBase.FM")).isEqualTo(null to "TranceBase.FM")
        assertThat(IcyTitle.split(" - Title only")).isEqualTo(null to "- Title only")
        assertThat(IcyTitle.split("Artist - ")).isEqualTo(null to "Artist -")
        assertThat(IcyTitle.split("Hip-Hop Nonstop")).isEqualTo(null to "Hip-Hop Nonstop")
    }
}
