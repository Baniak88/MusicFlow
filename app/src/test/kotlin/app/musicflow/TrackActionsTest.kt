package app.musicflow

import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.click
import androidx.compose.ui.test.performTextInput
import app.musicflow.core.model.MediaId
import app.musicflow.core.model.Track
import app.musicflow.data.repositories.PlaylistRepository
import app.musicflow.playback.engine.PlaybackEngine
import dagger.hilt.android.testing.HiltAndroidRule
import dagger.hilt.android.testing.HiltAndroidTest
import dagger.hilt.android.testing.HiltTestApplication
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import javax.inject.Inject

/** Reported: "adding to a playlist and to the queue doesn't work". Exercises the real UI path. */
@HiltAndroidTest
@RunWith(RobolectricTestRunner::class)
@Config(application = HiltTestApplication::class)
class TrackActionsTest {
    @get:Rule(order = 0) val hilt = HiltAndroidRule(this)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()
    @Inject lateinit var engine: PlaybackEngine
    @Inject lateinit var playlists: PlaylistRepository
    @Inject lateinit var library: app.musicflow.data.repositories.LibraryRepository
    @Inject lateinit var runtime: app.musicflow.playback.PlaybackRuntime

    @Before fun inject() = hilt.inject()

    private val tracks = (1..3).map { Track(MediaId("url:https://example.com/$it.mp3"), "Song $it", durationMs = 200_000) }

    private fun waitText(text: String) = compose.waitUntil(10_000) { compose.onAllNodesWithText(text).fetchSemanticsNodes().isNotEmpty() }

    private fun openTrackOptionsInPlayer() {
        compose.onNodeWithTag("mini_player").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.12f, centerY)) }
        compose.waitUntil(10_000) { compose.onAllNodes(hasTestTag("full_player")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More options"))[0].performClick()
        waitText("Track options")
        compose.onAllNodesWithText("Track options")[0].performClick()
    }

    @Test fun addToQueueFromThePlayerMenu() {
        compose.runOnUiThread { engine.play(tracks.take(2), 0) }
        waitText("Song 1")
        openTrackOptionsInPlayer()
        waitText("Add to queue")
        compose.onAllNodesWithText("Add to queue")[0].performClick()
        compose.waitUntil(5_000) { engine.state.value.queue.size == 3 }
        assertEquals("Song 1", engine.state.value.queue.last().track.title)
        waitText("Added to queue: Song 1")
    }

    @Test fun addToANewPlaylistFromThePlayerMenu() {
        compose.runOnUiThread { engine.play(tracks, 1) }
        waitText("Song 2")
        openTrackOptionsInPlayer()
        waitText("Add to playlist")
        compose.onAllNodesWithText("Add to playlist")[0].performClick()
        waitText("New playlist")
        compose.onAllNodesWithText("New playlist")[0].performClick()
        compose.waitUntil(5_000) { compose.onAllNodes(hasSetTextAction()).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Moja")
        compose.onAllNodes(hasText("Create"))[0].performClick()
        // The confirmation is shown on top of the open player.
        waitText("Added to Moja")
        val p = runBlocking { playlists.playlists.first().first { it.name == "Moja" } }
        val entries = runBlocking { playlists.entries(p.id).first() }
        assertEquals(listOf("Song 2"), entries.map { it.track.title })
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun aPlaylistOffersDownloadAll() {
        val yt = (1..2).map { Track(MediaId("yt:vid$it"), "Video $it", durationMs = 200_000) }
        runBlocking { val id = playlists.create("Offline mix"); playlists.add(id, yt) }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Offline mix")
        compose.onAllNodesWithText("Offline mix")[0].performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Download all")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Download all"))[0].performClick()
        waitText("Downloading 2 tracks")
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun aPlaylistWithNothingDownloadableSaysSo() {
        runBlocking { val id = playlists.create("Radio only"); playlists.add(id, listOf(Track(MediaId("radio:abc"), "Some station"))) }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Radio only")
        compose.onAllNodesWithText("Radio only")[0].performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Download all")).fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Download all"))[0].performClick()
        waitText("Nothing here can be downloaded (radio and SoundCloud can't be saved)")
    }

    @Test fun resumedRadioClearsConsecutiveSkipNotices() {
        val error = app.musicflow.core.model.ProviderError.Unavailable()
        val station = Track(MediaId("radio:hls/net/openfm/1"), "Top 2026 Hits")
        val notice = "Skipped “Radio Tok FM”: This content is unavailable."
        compose.waitForIdle()
        runtime.reportSkipped("Meloradio", error)
        waitText("Skipped “Meloradio”: This content is unavailable.")
        runtime.reportSkipped("Radio Tok FM", error)
        waitText(notice)
        compose.runOnUiThread { engine.play(listOf(station), 0) }
        waitText(station.title)
        compose.waitUntil(2_000) { compose.onAllNodesWithText(notice).fetchSemanticsNodes().isEmpty() }
        compose.runOnUiThread { engine.pause() }
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Skipped", substring = true).fetchSemanticsNodes().size)
    }

    @Test fun aSkippedSongIsExplained() {
        compose.waitForIdle()
        runtime.reportSkipped("Some Song", app.musicflow.core.model.ProviderError.Restricted(app.musicflow.core.model.ProviderError.Restricted.Reason.AGE))
        waitText("Skipped “Some Song”: This content is age-restricted and requires signing in, which MusicFlow does not support.")
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun removingFromAPlaylistIsInTheMenuAndCanBeUndone() {
        val id = runBlocking { playlists.create("Mix").also { playlists.add(it, tracks) } }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Mix")
        compose.onAllNodesWithText("Mix")[0].performClick()
        waitText("Song 2")
        // No remove button in the rows any more.
        assertEquals(0, compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Remove from playlist")).fetchSemanticsNodes().size)
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("More options"))[1].performClick()
        waitText("Remove from playlist")
        compose.onAllNodesWithText("Remove from playlist")[0].performClick()
        waitText("Removed: Song 2")
        compose.waitUntil(5_000) { runBlocking { playlists.entries(id).first() }.map { it.track.title } == listOf("Song 1", "Song 3") }
        compose.onAllNodesWithText("Undo")[0].performClick()
        compose.waitUntil(5_000) { runBlocking { playlists.entries(id).first() }.map { it.track.title } == listOf("Song 1", "Song 2", "Song 3") }
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun selectedSongsAreRemovedAndRestoredTogether() {
        val id = runBlocking { playlists.create("Group").also { playlists.add(it, tracks) } }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Group")
        compose.onAllNodesWithText("Group")[0].performClick()
        waitText("Select all")
        compose.onAllNodesWithText("Select all")[0].performClick()
        waitText("Remove (3)")
        compose.onAllNodesWithText("Remove (3)")[0].performClick()
        waitText("Remove from playlist")
        compose.onAllNodesWithText("Remove from playlist").let { it[it.fetchSemanticsNodes().lastIndex].performClick() }
        waitText("Undo")
        assertEquals(0, runBlocking { playlists.entries(id).first().size })
        compose.onAllNodesWithText("Undo")[0].performClick()
        compose.waitUntil(5_000) { runBlocking { playlists.entries(id).first() }.map { it.track.id } == tracks.map { it.id } }
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun emptyPlaylistSearchCanBeClearedAndSorted() {
        runBlocking { playlists.create("Sort mix").also { playlists.add(it, tracks.reversed()) } }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Sort mix")
        compose.onAllNodesWithText("Sort mix")[0].performClick()
        waitText("Sort")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("absent")
        waitText("No matching tracks")
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Clear playlist search"))[0].performClick()
        waitText("Song 3")
        compose.onAllNodesWithText("Sort")[0].performClick()
        waitText("Title")
        compose.onAllNodesWithText("Title")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Play")[0].performClick()
        compose.waitUntil(5_000) { engine.state.value.queue.size == 3 }
        assertEquals(tracks.map { it.id }, engine.state.value.queue.map { it.track.id })
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun selectingFilteredSongsDoesNotIncludeHiddenRows() {
        runBlocking { playlists.create("Filter mix").also { playlists.add(it, tracks) } }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Filter mix")
        compose.onAllNodesWithText("Filter mix")[0].performClick()
        waitText("Select all")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("Song 2")
        compose.waitForIdle()
        compose.onAllNodesWithText("Select all")[0].performClick()
        waitText("Remove (1)")
        assertEquals(0, compose.onAllNodesWithText("Song 1").fetchSemanticsNodes().size)
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun librarySearchMatchesPolishPlaylistNamesAndCanBeClosed() {
        runBlocking {
            playlists.create("Łódź nocą")
            playlists.create("Morning")
        }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Morning")
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Search library"))[0].performClick()
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("lodz")
        waitText("Łódź nocą")
        assertEquals(0, compose.onAllNodesWithText("Morning").fetchSemanticsNodes().size)
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Close library search"))[0].performClick()
        waitText("Morning")
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun tappingHandleMovesSongWithoutDragging() {
        val id = runBlocking { playlists.create("Order").also { playlists.add(it, tracks) } }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Order")
        compose.onAllNodesWithText("Order")[0].performClick()
        waitText("Song 1")
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Drag to reorder"))[0].performClick()
        waitText("Move to bottom")
        compose.onAllNodesWithText("Move to bottom")[0].performClick()
        compose.waitUntil(5_000) {
            runBlocking { playlists.entries(id).first() }.map { it.track.title } == listOf("Song 2", "Song 3", "Song 1")
        }
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun favoritesPlayOnlyMatchingTracksAndClearRestoresTheList() {
        runBlocking { tracks.forEach { library.setFavorite(it, true) } }
        compose.onNodeWithTag("tab_library").performClick()
        waitText("Liked songs")
        compose.onAllNodesWithText("Liked songs")[0].performClick()
        waitText("Search tracks, artists or albums")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("2")
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Song 1").fetchSemanticsNodes().size)
        compose.onAllNodesWithText("Play")[0].performClick()
        compose.waitUntil(5_000) { engine.state.value.queue.size == 1 }
        assertEquals("Song 2", engine.state.value.current?.title)
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Clear search"))[0].performClick()
        waitText("Song 1")
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun filteredQueuePlaysOriginalIndexAndKeepsHiddenSongs() {
        compose.runOnUiThread { engine.play(tracks, 0) }
        waitText("Song 1")
        compose.onNodeWithTag("mini_player").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.12f, centerY)) }
        waitText("Now playing")
        compose.onAllNodesWithText("Now playing")[0].performClick()
        waitText("Search the queue")
        compose.onAllNodes(hasSetTextAction())[0].performTextInput("3")
        compose.waitForIdle()
        assertEquals(0, compose.onAllNodesWithText("Song 2").fetchSemanticsNodes().size)
        compose.onAllNodesWithText("Song 3")[0].performClick()
        compose.waitUntil(5_000) { engine.state.value.currentIndex == 2 }
        assertEquals(3, engine.state.value.queue.size)
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Clear queue search"))[0].performClick()
        waitText("Song 2")
    }

    @Config(qualifiers = "w393dp-h852dp-xhdpi")
    @Test fun closingClearConfirmationLeavesQueueIntact() {
        compose.runOnUiThread { engine.play(tracks, 0) }
        waitText("Song 1")
        compose.onNodeWithTag("mini_player").performTouchInput { click(androidx.compose.ui.geometry.Offset(width * 0.12f, centerY)) }
        waitText("Now playing")
        compose.onAllNodesWithText("Now playing")[0].performClick()
        waitText("Clear")
        compose.onAllNodesWithText("Clear")[0].performClick()
        waitText("Clear the queue?")
        compose.onAllNodesWithText("Close")[0].performClick()
        compose.waitForIdle()
        assertEquals(3, engine.state.value.queue.size)
    }
}
