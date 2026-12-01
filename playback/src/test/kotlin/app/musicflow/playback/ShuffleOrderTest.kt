package app.musicflow.playback

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.test.utils.TestExoPlayerBuilder
import androidx.test.core.app.ApplicationProvider
import app.musicflow.playback.queue.ForwardShuffleOrder
import com.google.common.truth.Truth.assertThat
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.random.Random

class ForwardShuffleOrderTest {
    private var current = 0

    private fun walk(o: ForwardShuffleOrder): List<Int> {
        val out = mutableListOf<Int>()
        var i = o.firstIndex
        while (i != C.INDEX_UNSET) { out += i; i = o.getNextIndex(i) }
        return out
    }

    @Test fun startsWithTheCurrentTrackAndPlaysEveryTrackOnce() {
        repeat(50) { seed ->
            val o = ForwardShuffleOrder.startingWith(7, 20, { 7 }, Random(seed))
            val order = walk(o)
            assertThat(order.first()).isEqualTo(7)
            assertThat(order.sorted()).isEqualTo((0 until 20).toList())
        }
    }

    @Test fun addedTracksLandAfterTheCurrentOne() {
        current = 3
        var o: androidx.media3.exoplayer.source.ShuffleOrder = ForwardShuffleOrder.startingWith(3, 10, { current }, Random(1))
        // Walk to the 6th track in shuffle order: it is now playing.
        current = walk(o as ForwardShuffleOrder)[5]
        val playedSoFar = walk(o).take(6)
        o = o.cloneAndInsert(10, 5) // autoplay / "add to queue" appends five tracks
        val order = walk(o as ForwardShuffleOrder)
        assertThat(order.take(6)).isEqualTo(playedSoFar)
        assertThat(order.drop(6)).containsAtLeast(10, 11, 12, 13, 14)
        assertThat(order.sorted()).isEqualTo((0 until 15).toList())
    }

    @Test fun playNextPlaysNextAlsoWhenShuffling() {
        current = 4
        val o = ForwardShuffleOrder.startingWith(4, 8, { current }, Random(2)).cloneAndInsert(5, 1) as ForwardShuffleOrder
        assertThat(walk(o).take(2)).containsExactly(4, 5).inOrder()
        assertThat(walk(o).sorted()).isEqualTo((0 until 9).toList())
    }

    @Test fun newQueueStartsWithItsStartItem() {
        val o = ForwardShuffleOrder.startingWith(0, 3, { 0 }, Random(4)).cloneAndSet(10, 6) as ForwardShuffleOrder
        assertThat(walk(o).first()).isEqualTo(6)
        assertThat(walk(o).sorted()).isEqualTo((0 until 10).toList())
    }

    @Test fun removeAndMoveKeepOrder() {
        current = 0
        val o = ForwardShuffleOrder.startingWith(0, 6, { current }, Random(3))
        val before = walk(o)
        val removed = walk(o.cloneAndRemove(2, 3) as ForwardShuffleOrder)
        assertThat(removed).isEqualTo(before.filter { it != 2 }.map { if (it > 2) it - 1 else it })
        // Moving queue item 1 to the end: same play order, renumbered.
        val moved = walk(o.cloneAndMove(1, 2, 5) as ForwardShuffleOrder)
        val renumber = mapOf(0 to 0, 1 to 5, 2 to 1, 3 to 2, 4 to 3, 5 to 4)
        assertThat(moved).isEqualTo(before.map { renumber.getValue(it) })
    }
}

/** The same order on a real ExoPlayer: a shuffled list started anywhere plays every track. */
@RunWith(RobolectricTestRunner::class)
class ShuffledPlaybackTest {
    private lateinit var player: ExoPlayer

    @After fun tearDown() = player.release()

    @Test fun shuffledListStartedInTheMiddlePlaysEverything() {
        player = TestExoPlayerBuilder(ApplicationProvider.getApplicationContext()).build()
        player.setShuffleOrder(ForwardShuffleOrder.startingWith(-1, 0, { player.currentMediaItemIndex }))
        player.addListener(object : Player.Listener {
            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && player.shuffleModeEnabled)
                    player.setShuffleOrder(ForwardShuffleOrder.startingWith(player.currentMediaItemIndex, player.mediaItemCount, { player.currentMediaItemIndex }))
            }
        })
        player.shuffleModeEnabled = true
        player.setMediaItems((0 until 12).map { MediaItem.Builder().setMediaId("t$it").setUri("https://example.invalid/$it").build() }, 9, 0)
        org.robolectric.shadows.ShadowLooper.idleMainLooper()
        assertThat(player.currentMediaItemIndex).isEqualTo(9)

        val visited = mutableListOf(player.currentMediaItemIndex)
        while (player.hasNextMediaItem()) { player.seekToNextMediaItem(); visited += player.currentMediaItemIndex }
        assertThat(visited.sorted()).isEqualTo((0 until 12).toList())

        // Tracks appended while shuffling are still ahead.
        player.addMediaItems((12 until 15).map { MediaItem.Builder().setMediaId("t$it").setUri("https://example.invalid/$it").build() })
        assertThat(player.hasNextMediaItem()).isTrue()
    }
}
