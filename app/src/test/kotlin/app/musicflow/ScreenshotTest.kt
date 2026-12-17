package app.musicflow

import androidx.compose.ui.test.click
import androidx.compose.ui.test.swipeUp
import androidx.compose.ui.test.performTouchInput
import android.graphics.Bitmap
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.performTextInput
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import kotlinx.coroutines.flow.first

/**
 * Renders the main screens at a phone size to PNG files for a visual review (no device needed).
 * Opt-in: `MF_SCREENSHOTS=<dir> ./gradlew :app:testDebugUnitTest --tests '*ScreenshotTest*'`.
 */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(application = HiltTestApplication::class, qualifiers = "w393dp-h852dp-xhdpi")
class ScreenshotTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @javax.inject.Inject lateinit var engine: app.musicflow.playback.engine.PlaybackEngine
    @javax.inject.Inject lateinit var playlists: app.musicflow.data.repositories.PlaylistRepository
    @javax.inject.Inject lateinit var library: app.musicflow.data.repositories.LibraryRepository

    @javax.inject.Inject lateinit var settings: app.musicflow.data.repositories.SettingsRepository

    private val dir = System.getenv("MF_SCREENSHOTS")

    @Before fun setUp() {
        assumeTrue("screenshots not requested", !dir.isNullOrBlank())
        hilt.inject()
    }

    private fun shot(name: String) {
        compose.waitForIdle()
        Thread.sleep(300)
        compose.waitForIdle()
        val bmp = compose.onRoot().captureToImage().asAndroidBitmap()
        File(dir!!).mkdirs()
        File(dir, "$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Config(qualifiers = "pl-rPL-w360dp-h800dp-xhdpi")
    @Test fun compactPolishPlaylist() {
        val tracks = listOf("Rysa na szkle" to "Urszula", "Everlasting Love" to "Sandra", "Daj Mi Znać" to "Sobel").mapIndexed { i, (t, a) ->
            app.musicflow.core.model.Track(app.musicflow.core.model.MediaId("url:https://example.com/$i.mp3"), t,
                artists = listOf(app.musicflow.core.model.ArtistRef(null, a)), durationMs = 200_000)
        }
        val previous = kotlinx.coroutines.runBlocking { settings.current() }
        try {
            kotlinx.coroutines.runBlocking {
                settings.setAccent(app.musicflow.core.model.AccentColor.BLUE)
                settings.setAmoled(true)
                playlists.add(playlists.create("Euphoric Videos"), tracks)
            }
            compose.runOnUiThread { engine.play(tracks, 0) }
            compose.onNodeWithTag("tab_library").performClick()
            compose.waitUntil(10_000) { compose.onAllNodesWithText("Euphoric Videos").fetchSemanticsNodes().isNotEmpty() }
            compose.onAllNodesWithText("Euphoric Videos")[0].performClick()
            compose.waitUntil(10_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
            shot("playlist-pl")
            compose.onAllNodes(hasSetTextAction())[0].performTextInput("sandra")
            shot("filter-pl")
        } finally {
            kotlinx.coroutines.runBlocking {
                settings.setAccent(previous.accent)
                settings.setAmoled(previous.amoledBlack)
            }
        }
    }

    @Test fun mainScreens() {
        kotlinx.coroutines.runBlocking { listOf("RADIO", "Rock", "Polski Eurodance", "Set Club Retro").forEach { playlists.create(it) } }
        val tracks = listOf("Rysa na szkle" to "Urszula", "Everlasting Love" to "Sandra", "Daj Mi Znać" to "Sobel").mapIndexed { i, (t, a) ->
            app.musicflow.core.model.Track(app.musicflow.core.model.MediaId("url:https://example.com/$i.mp3"), t,
                artists = listOf(app.musicflow.core.model.ArtistRef(null, a)), durationMs = 200_000)
        }
        kotlinx.coroutines.runBlocking {
            playlists.add(playlists.playlists.first().single { it.name == "Rock" }.id, tracks)
        }
        // Some listening history, so Home shows "Continue listening".
        kotlinx.coroutines.runBlocking {
            val now = System.currentTimeMillis()
            (tracks + listOf("Hangnail" to "Nickelback", "Kombii" to "Pokolenie", "Zalef" to "Krzyk").mapIndexed { i, (t, a) ->
                app.musicflow.core.model.Track(app.musicflow.core.model.MediaId("url:https://example.com/h$i.mp3"), t, listOf(app.musicflow.core.model.ArtistRef(null, a)), durationMs = 200_000)
            }).forEachIndexed { i, t -> library.remember(t); library.recordPlay(t, now - (i + 1) * 600_000L, 60_000, userSkipped = false) }
        }
        compose.runOnUiThread { engine.play(tracks, 0) }
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Rysa na szkle").fetchSemanticsNodes().isNotEmpty() }
        shot("01-home")
        compose.onNodeWithTag("tab_explore").performClick(); shot("02-explore")
        compose.onNodeWithTag("tab_search").performClick(); shot("03-search")
        compose.onNodeWithTag("tab_library").performClick(); shot("04-library")
        compose.onAllNodesWithText("Rock")[0].performClick()
        compose.waitUntil(10_000) { compose.onAllNodesWithText("Select all").fetchSemanticsNodes().isNotEmpty() }
        shot("05-playlist")
        compose.onAllNodesWithText("Select all")[0].performClick()
        shot("05-selection")
        compose.onAllNodesWithText("Cancel")[0].performClick()
        compose.onNodeWithTag("tab_library").performClick()
        compose.onAllNodesWithText("Downloaded")[0].performClick(); shot("06-downloads")
        compose.onNodeWithTag("tab_home").performClick()
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Settings"))[0].performClick(); shot("07-settings")
        compose.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top + 10f) }; shot("08-settings-2")
        compose.onRoot().performTouchInput { swipeUp(startY = bottom * 0.9f, endY = top + 10f) }; shot("09-settings-3")
        compose.onNodeWithTag("mini_player").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.12f, centerY)) }
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasTestTag("full_player")).fetchSemanticsNodes().isNotEmpty() }
        shot("10-player")
    }
}
