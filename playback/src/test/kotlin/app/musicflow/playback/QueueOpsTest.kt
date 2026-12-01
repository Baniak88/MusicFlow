package app.musicflow.playback

import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.media3.test.utils.robolectric.TestPlayerRunHelper
import androidx.test.core.app.ApplicationProvider
import app.musicflow.playback.queue.QueueOps
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

/** "Add to queue" / "Play next" on a real ExoPlayer, in the states a user meets. */
@RunWith(RobolectricTestRunner::class)
class QueueOpsTest {
    private val player: ExoPlayer = TestExoPlayerBuilder(ApplicationProvider.getApplicationContext()).build()
    private fun item(n: Int) = MediaItem.Builder().setMediaId("t$n").setUri("asset:///none$n.mp3").build()

    @After fun tearDown() = player.release()

    @Test fun emptyQueueStartsPlaying() {
        QueueOps.addToQueue(player, listOf(item(1), item(2)))
        assertThat(player.mediaItemCount).isEqualTo(2)
        assertThat(player.currentMediaItemIndex).isEqualTo(0)
        assertThat(player.playWhenReady).isTrue()
    }

    @Test fun afterTheQueueStoppedTheAddedSongsPlay() {
        // A queue that stopped (here: never prepared = idle, as after an error or "stop").
        player.setMediaItems(listOf(item(1), item(2)))
        assertThat(player.playbackState).isEqualTo(Player.STATE_IDLE)
        QueueOps.addToQueue(player, listOf(item(3)))
        assertThat(player.currentMediaItemIndex).isEqualTo(2) // starts at the added song, not song 1
        assertThat(player.playWhenReady).isTrue()
    }

    @Test fun aPausedPlayerStaysPausedAndKeepsItsSong() {
        player.setMediaSource(androidx.media3.test.utils.FakeMediaSource())
        player.prepare()
        TestPlayerRunHelper.runUntilPlaybackState(player, Player.STATE_READY)
        assertThat(player.playWhenReady).isFalse() // paused by the user
        QueueOps.addToQueue(player, listOf(item(3)))
        assertThat(player.mediaItemCount).isEqualTo(2)
        assertThat(player.currentMediaItemIndex).isEqualTo(0)
        assertThat(player.playWhenReady).isFalse()
    }

    @Test fun afterTheLastSongEndedTheAddedSongPlays() {
        player.setMediaSource(androidx.media3.test.utils.FakeMediaSource())
        player.prepare()
        player.play()
        TestPlayerRunHelper.runUntilPlaybackState(player, Player.STATE_ENDED)
        QueueOps.addToQueue(player, listOf(item(3)))
        assertThat(player.currentMediaItemIndex).isEqualTo(1)
        assertThat(player.playWhenReady).isTrue()
    }

    @Test fun playNextWhenStoppedPlaysIt() {
        player.setMediaItems(listOf(item(1), item(2)))
        QueueOps.playNext(player, item(9))
        assertThat(player.getMediaItemAt(1).mediaId).isEqualTo("t9")
        assertThat(player.currentMediaItemIndex).isEqualTo(1)
        assertThat(player.playWhenReady).isTrue()
    }
}
