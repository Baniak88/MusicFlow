package app.musicflow.playback.effects

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.pow

/**
 * Measures the loudness of a song whose source states none (Audius, SoundCloud, hearthis.at), so
 * it can be levelled like YouTube's. Audio passes through unchanged; the service turns [levelLufs]
 * into the player's volume, one constant-like gain per song.
 *
 * Integrated loudness after ITU-R BS.1770 (K-weighting, 400 ms blocks, gates at −70 LUFS and
 * 10 dB below the level so far) over everything heard of the song. It is averaged with an expected
 * level that counts as a few seconds of audio: the start is not a blast, and a quiet intro does
 * not raise the volume before the loud part. Seeking keeps what was measured.
 */
@UnstableApi
class TrackLoudnessMeter : BaseAudioProcessor() {
    private class Song(val expectedLufs: Double, val expectedBlocks: Int)

    @Volatile private var song: Song? = null
    private var measured: Song? = null

    /** Best estimate for the song so far (LUFS); null while not measuring. */
    @Volatile var levelLufs: Float? = null
        private set

    /** Audio measured so far, in ms (without silence and quiet passages). */
    @Volatile var measuredMs: Long = 0
        private set

    private var channels = 2
    private var k = KWeighting(48_000, 2)
    private var blockSamples = 19_200
    private var blockFrames = 0
    private var blockSum = 0.0
    private var energy = 0.0
    private var blocks = 0

    /** Starts a new song. [rememberedLufs]: its level from an earlier play, trusted more than the default. */
    fun start(rememberedLufs: Float?) {
        val s = if (rememberedLufs != null) Song(rememberedLufs.toDouble(), REMEMBERED_BLOCKS) else Song(TYPICAL_LUFS, TYPICAL_BLOCKS)
        levelLufs = s.expectedLufs.toFloat()
        measuredMs = 0
        song = s
    }

    fun stop() { song = null; levelLufs = null; measuredMs = 0 }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) throw AudioProcessor.UnhandledAudioFormatException(inputAudioFormat)
        return inputAudioFormat
    }

    override fun onFlush(streamMetadata: AudioProcessor.StreamMetadata) {
        channels = inputAudioFormat.channelCount.coerceAtLeast(1)
        val rate = inputAudioFormat.sampleRate.coerceAtLeast(8_000)
        k = KWeighting(rate, channels)
        blockSamples = rate * 4 / 10
        blockFrames = 0
        blockSum = 0.0
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return
        val s = song
        if (s !== measured) {
            measured = s
            energy = 0.0; blocks = 0; blockFrames = 0; blockSum = 0.0
        }
        if (s != null) measure(inputBuffer.duplicate().order(ByteOrder.LITTLE_ENDIAN), s)
        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()
    }

    private fun measure(input: ByteBuffer, s: Song) {
        while (input.remaining() >= 2 * channels) {
            for (c in 0 until channels) {
                val w = k.process(c, input.short / 32768.0)
                blockSum += w * w
            }
            if (++blockFrames >= blockSamples) {
                onBlock(blockSum / blockFrames, s)
                blockFrames = 0
                blockSum = 0.0
            }
        }
    }

    private fun onBlock(meanSquare: Double, s: Song) {
        if (meanSquare <= 0) return
        val lufs = lufsOf(meanSquare)
        if (lufs < ABSOLUTE_GATE || lufs < level(s) - RELATIVE_GATE_DB) return
        energy += meanSquare
        blocks++
        if (song !== s) return // another song was started meanwhile
        levelLufs = level(s).toFloat()
        measuredMs = blocks * 400L
    }

    private fun level(s: Song): Double =
        lufsOf((10.0.pow((s.expectedLufs + 0.691) / 10) * s.expectedBlocks + energy) / (s.expectedBlocks + blocks))

    private fun lufsOf(meanSquare: Double) = -0.691 + 10 * log10(meanSquare)

    companion object {
        /** Typical loudness of released music and DJ mixes, assumed until the song was heard. */
        const val TYPICAL_LUFS = -10.0
        private const val TYPICAL_BLOCKS = 15 // 6 s
        private const val REMEMBERED_BLOCKS = 75 // 30 s
        private const val ABSOLUTE_GATE = -70.0
        private const val RELATIVE_GATE_DB = 10.0
    }
}
