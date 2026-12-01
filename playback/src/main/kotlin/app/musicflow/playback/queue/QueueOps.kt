package app.musicflow.playback.queue

import androidx.media3.common.MediaItem
import androidx.media3.common.Player

/**
 * Queue edits that also start playback when the player has nothing to play: an empty queue, a
 * finished one (all songs played) or one stopped by an error. A paused player stays paused.
 */
object QueueOps {
    private fun stopped(p: Player) = p.mediaItemCount == 0 || p.playbackState == Player.STATE_ENDED || p.playbackState == Player.STATE_IDLE

    /** Appends [items]; when nothing is playing, playback starts at the first of them. */
    fun addToQueue(p: Player, items: List<MediaItem>) {
        if (items.isEmpty()) return
        val start = p.mediaItemCount
        val wasStopped = stopped(p)
        p.addMediaItems(items)
        if (wasStopped) {
            p.seekToDefaultPosition(start)
            p.prepare()
            p.play()
        }
    }

    /** Inserts [item] after the current song; when nothing is playing, it starts now. */
    fun playNext(p: Player, item: MediaItem) {
        if (p.mediaItemCount == 0) { addToQueue(p, listOf(item)); return }
        val wasStopped = stopped(p)
        val at = p.currentMediaItemIndex + 1
        p.addMediaItem(at, item)
        if (wasStopped) {
            p.seekToDefaultPosition(at)
            p.prepare()
            p.play()
        }
    }
}
