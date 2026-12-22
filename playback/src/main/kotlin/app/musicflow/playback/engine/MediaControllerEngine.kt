package app.musicflow.playback.engine

import android.content.ComponentName
import android.content.Context
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import app.musicflow.core.common.ApplicationScope
import app.musicflow.core.model.RepeatMode
import app.musicflow.core.model.Track
import app.musicflow.data.repositories.LibraryRepository
import app.musicflow.playback.MediaItems
import app.musicflow.playback.service.MusicService
import com.google.common.util.concurrent.MoreExecutors
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Connects to [MusicService] through a [MediaController] (the same API Android Auto and the
 * system UI use) and exposes its state as flows. Commands issued before the connection is
 * established are queued and replayed once connected.
 */
@UnstableApi
@Singleton
class MediaControllerEngine @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val scope: CoroutineScope,
    private val library: LibraryRepository,
    private val runtime: app.musicflow.playback.PlaybackRuntime,
) : PlaybackEngine {

    private val _state = MutableStateFlow(PlaybackState())
    override val state: StateFlow<PlaybackState> = _state.asStateFlow()

    private var controller: MediaController? = null
    private val pending = ArrayDeque<(MediaController) -> Unit>()
    private var connecting = false
    private var pendingReplacement = false

    init { connect() }

    private fun connect() {
        if (controller != null || connecting) return
        connecting = true
        // MediaController is bound to the thread that builds it: always use the main thread.
        scope.launch(Dispatchers.Main.immediate) {
            runCatching {
                val token = SessionToken(context, ComponentName(context, MusicService::class.java))
                MediaController.Builder(context, token).buildAsync().await()
            }.onSuccess { c ->
                controller = c
                c.addListener(listener)
                // A tap during connection already supplies a complete queue.
                if (!pendingReplacement) restoreIfEmpty(c)
                pendingReplacement = false
                refresh(c)
                while (pending.isNotEmpty()) pending.removeFirst().invoke(c)
            }.onFailure {
                _state.value = _state.value.copy(errorMessage = it.message)
            }
            connecting = false
        }
    }

    /** Shows the last session's queue (paused) after a cold start, like most music apps. */
    private suspend fun restoreIfEmpty(c: MediaController) {
        if (c.mediaItemCount > 0) return
        val tracks = runCatching { library.restoreQueue() }.getOrDefault(emptyList())
        // The user may have pressed Play while Room was reading the last session.
        if (tracks.isEmpty() || c.mediaItemCount > 0) return
        val prefs = context.getSharedPreferences("playback_state", Context.MODE_PRIVATE)
        val index = prefs.getInt(MusicService.KEY_INDEX, 0).coerceIn(0, tracks.lastIndex)
        c.setMediaItems(tracks.map(MediaItems::toMediaItem), index, prefs.getLong(MusicService.KEY_POSITION, 0))
        c.shuffleModeEnabled = prefs.getBoolean(MusicService.KEY_SHUFFLE, false)
        c.repeatMode = prefs.getInt(MusicService.KEY_REPEAT, Player.REPEAT_MODE_OFF)
        c.prepare()
    }

    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    private fun withController(replacesQueue: Boolean = false, block: (MediaController) -> Unit) {
        if (android.os.Looper.myLooper() != android.os.Looper.getMainLooper()) {
            mainHandler.post { withController(replacesQueue, block) }
            return
        }
        val c = controller
        if (c != null) block(c) else {
            if (replacesQueue) pendingReplacement = true
            pending.addLast(block)
            connect()
        }
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            // Buffering, position and audio events do not change the order or track metadata.
            refresh(player, rebuildQueue = events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED))
        }
    }

    /** Queue indices in the order they will play (the shuffle order while shuffling). */
    private fun playOrder(p: Player): List<Int> {
        val t = p.currentTimeline
        if (!p.shuffleModeEnabled || t.isEmpty || t.windowCount != p.mediaItemCount) return (0 until p.mediaItemCount).toList()
        val order = ArrayList<Int>(t.windowCount)
        var i = t.getFirstWindowIndex(true)
        while (i != androidx.media3.common.C.INDEX_UNSET && order.size < t.windowCount) {
            order += i
            i = t.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, true)
        }
        return if (order.size == t.windowCount) order else (0 until p.mediaItemCount).toList()
    }

    private fun refresh(p: Player, rebuildQueue: Boolean = true) {
        // Avoid decoding every item's JSON on the main thread for each playback event.
        val queue = if (!rebuildQueue) _state.value.queue else playOrder(p).mapNotNull { i ->
            val item = p.getMediaItemAt(i)
            MediaItems.toTrack(item)?.let { QueueEntry(i, "${item.mediaId}#$i", it) }
        }
        val current = p.currentMediaItem?.let(MediaItems::toTrack)
        _state.value = PlaybackState(
            connected = true,
            current = current,
            currentIndex = p.currentMediaItemIndex,
            queue = queue,
            isPlaying = p.isPlaying,
            isBuffering = p.playbackState == Player.STATE_BUFFERING,
            // After an error nothing plays and togglePlayPause() retries: the button must say Play.
            playWhenReady = p.playWhenReady && p.playerError == null,
            durationMs = p.duration.takeIf { it > 0 } ?: current?.durationMs,
            shuffle = p.shuffleModeEnabled,
            repeat = MusicService.repeatOf(p.repeatMode),
            speed = p.playbackParameters.speed,
            hasNext = p.hasNextMediaItem(),
            hasPrevious = p.hasPreviousMediaItem() || p.currentPosition > 3_000,
            errorMessage = p.playerError?.message,
            queueTitle = p.playlistMetadata.title?.toString(),
            onAir = current?.takeIf { it.id.providerId == "radio" }?.let { station ->
                val md = p.currentMediaItem?.mediaMetadata
                val title = md?.title?.toString()?.takeIf { it.isNotBlank() && it != station.title }
                // The service writes "artist · station" (or just the station for ICY titles); keep only the artist.
                val artist = md?.artist?.toString()?.removeSuffix(" · ${station.title}")?.takeIf { it.isNotBlank() && it != station.title }
                title?.let { OnAir(it, artist, md?.artworkUri?.toString()?.takeIf { a -> a != station.artworkUrl }) }
            },
        )
    }

    override val progress: Flow<Progress> = flow {
        while (true) {
            val c = controller
            if (c != null) emit(Progress(c.currentPosition.coerceAtLeast(0), c.bufferedPosition, c.duration.takeIf { it > 0 }))
            delay(if (c?.isPlaying == true) 250 else 1_000)
        }
    }.flowOn(Dispatchers.Main.immediate)

    private fun items(tracks: List<Track>): List<MediaItem> = tracks.map(MediaItems::toMediaItem)

    override fun play(tracks: List<Track>, startIndex: Int, shuffle: Boolean, source: String?) {
        if (tracks.isEmpty()) return
        scope.launch { runCatching { library.rememberAll(tracks) } } // DB work off the main thread
        withController(replacesQueue = true) { c ->
            c.playlistMetadata = androidx.media3.common.MediaMetadata.Builder().setTitle(source).build()
            c.shuffleModeEnabled = shuffle
            val start = if (shuffle && startIndex == 0) tracks.indices.random() else startIndex.coerceIn(0, tracks.lastIndex)
            c.setMediaItems(items(tracks), start, 0)
            c.prepare()
            c.play()
        }
    }

    override fun playNext(track: Track) = withController { c ->
        if (c.mediaItemCount == 0) { play(listOf(track)); return@withController }
        scope.launch { runCatching { library.rememberAll(listOf(track)) } }
        app.musicflow.playback.queue.QueueOps.playNext(c, MediaItems.toMediaItem(track))
    }

    override fun prefetch(tracks: List<Track>) {
        val todo = tracks.asSequence().filter { it.id.providerId !in NO_PREFETCH }.distinctBy { it.id }.take(PREFETCH_MAX).toList()
        if (todo.isEmpty()) return
        scope.launch(kotlinx.coroutines.Dispatchers.IO) {
            val resolve = runtime.prefetcher ?: return@launch // service not running yet: nothing to warm
            // One at a time: gentle on the providers, and the first result is ready soonest.
            todo.forEach { t -> runCatching { resolve(t) } }
        }
    }

    override fun addToQueue(tracks: List<Track>) = withController { c ->
        scope.launch { runCatching { library.rememberAll(tracks) } }
        app.musicflow.playback.queue.QueueOps.addToQueue(c, items(tracks))
    }

    override fun togglePlayPause() = withController { c ->
        if (c.playWhenReady && (c.isPlaying || c.playbackState == Player.STATE_BUFFERING)) c.pause() else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    override fun pause() = withController { it.pause() }
    override fun next() = withController { it.seekToNext() }
    override fun previous() = withController { it.seekToPrevious() }
    override fun seekTo(positionMs: Long) = withController { it.seekTo(positionMs.coerceAtLeast(0)) }
    override fun skipToQueueItem(index: Int) = withController { c ->
        if (index in 0 until c.mediaItemCount) { c.seekToDefaultPosition(index); c.prepare(); c.play() }
    }
    override fun removeFromQueue(index: Int) = withController { c -> if (index in 0 until c.mediaItemCount) c.removeMediaItem(index) }
    override fun moveQueueItem(from: Int, to: Int) = withController { c ->
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
    }
    override fun clearQueue() = withController { it.clearMediaItems() }
    override fun setShuffle(enabled: Boolean) = withController { it.shuffleModeEnabled = enabled }
    override fun cycleRepeat() = withController { c ->
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }
    override fun setSpeed(speed: Float) = withController { it.playbackParameters = PlaybackParameters(speed.coerceIn(0.5f, 2f)) }

    companion object {
        fun repeatLabel(r: RepeatMode) = r.name
    }

}

/** Local files need no resolution; live radio and direct links must not be opened early. */
private val NO_PREFETCH = setOf("local", "radio", "url")
private const val PREFETCH_MAX = 3
