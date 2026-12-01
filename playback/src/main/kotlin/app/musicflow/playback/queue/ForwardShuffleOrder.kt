package app.musicflow.playback.queue

import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.source.ShuffleOrder
import kotlin.random.Random

/**
 * Shuffle order that never "loses" tracks.
 *
 * Media3's default order permutes the whole queue independently of where playback starts, so a
 * list started in the middle of that permutation stops halfway (everything shuffled *before* the
 * first track is never played), and tracks added later can land in the already-played part.
 * Here:
 *  - [startingWith] puts the current track first and shuffles the rest after it;
 *  - inserted tracks (Add to queue, autoplay) go to random places *after* the current track;
 *  - "Play next" (an insert right after the current item) plays next, shuffle or not;
 *  - a new queue (setMediaItems) starts with its start item;
 *  - moving items keeps the order.
 */
@OptIn(UnstableApi::class)
class ForwardShuffleOrder(
    private val order: IntArray,
    private val current: () -> Int,
    private val random: Random = Random.Default,
) : ShuffleOrder {
    private val position = IntArray(order.size).also { p -> order.forEachIndexed { pos, idx -> p[idx] = pos } }

    override fun getLength() = order.size
    override fun getNextIndex(index: Int) = position[index].let { if (it + 1 < order.size) order[it + 1] else C_INDEX_UNSET }
    override fun getPreviousIndex(index: Int) = position[index].let { if (it > 0) order[it - 1] else C_INDEX_UNSET }
    override fun getLastIndex() = if (order.isEmpty()) C_INDEX_UNSET else order.last()
    override fun getFirstIndex() = if (order.isEmpty()) C_INDEX_UNSET else order.first()

    override fun cloneAndInsert(insertionIndex: Int, insertionCount: Int): ShuffleOrder {
        val shifted = order.map { if (it >= insertionIndex) it + insertionCount else it }.toMutableList()
        val inserted = (insertionIndex until insertionIndex + insertionCount).toList()
        val cur = current().takeIf { it >= 0 && order.isNotEmpty() }?.let { if (it >= insertionIndex) it + insertionCount else it }
        val curPos = cur?.let { shifted.indexOf(it) } ?: -1
        if (curPos < 0) {
            // Nothing is playing yet (a fresh queue): plain shuffle of everything.
            return ForwardShuffleOrder((shifted + inserted).shuffled(random).toIntArray(), current, random)
        }
        if (insertionCount == 1 && cur != null && insertionIndex == cur + 1) {
            // "Play next": right after the current track in the shuffle order too.
            shifted.addAll(curPos + 1, inserted)
            return ForwardShuffleOrder(shifted.toIntArray(), current, random)
        }
        inserted.shuffled(random).forEach { idx ->
            shifted.add(random.nextInt(curPos + 1, shifted.size + 1), idx)
        }
        return ForwardShuffleOrder(shifted.toIntArray(), current, random)
    }

    override fun cloneAndRemove(indexFrom: Int, indexToExclusive: Int): ShuffleOrder {
        val count = indexToExclusive - indexFrom
        val kept = order.filter { it < indexFrom || it >= indexToExclusive }.map { if (it >= indexToExclusive) it - count else it }
        return ForwardShuffleOrder(kept.toIntArray(), current, random)
    }

    override fun cloneAndMove(indexFrom: Int, indexToExclusive: Int, newIndexFrom: Int): ShuffleOrder {
        // Same items in the same shuffle positions, renumbered to their new queue indices.
        val n = order.size
        val queue = (0 until n).toMutableList()
        val moved = queue.subList(indexFrom, indexToExclusive).toList()
        repeat(moved.size) { queue.removeAt(indexFrom) }
        queue.addAll(newIndexFrom, moved)
        val newIndexOf = IntArray(n).also { m -> queue.forEachIndexed { newIdx, oldIdx -> m[oldIdx] = newIdx } }
        return ForwardShuffleOrder(order.map { newIndexOf[it] }.toIntArray(), current, random)
    }

    /** A whole new queue of [insertionCount] items (setMediaItems), playback starting at [startIndex]. */
    override fun cloneAndSet(insertionCount: Int, startIndex: Int): ShuffleOrder =
        startingWith(startIndex, insertionCount, current, random)

    override fun cloneAndClear(): ShuffleOrder = ForwardShuffleOrder(IntArray(0), current, random)

    /** The shuffle position of [index] in this order (for tests and diagnostics). */
    fun positionOf(index: Int) = position[index]

    companion object {
        private const val C_INDEX_UNSET = androidx.media3.common.C.INDEX_UNSET

        /** [first] plays now; every other item of a [length]-item queue follows in random order. */
        fun startingWith(first: Int, length: Int, current: () -> Int, random: Random = Random.Default): ForwardShuffleOrder {
            if (length == 0) return ForwardShuffleOrder(IntArray(0), current, random)
            val rest = (0 until length).filter { it != first }.shuffled(random)
            val start = first.takeIf { it in 0 until length }
            return ForwardShuffleOrder((listOfNotNull(start) + rest).toIntArray(), current, random)
        }
    }
}
