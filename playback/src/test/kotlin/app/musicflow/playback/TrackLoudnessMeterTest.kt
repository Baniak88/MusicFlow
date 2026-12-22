package app.musicflow.playback

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import app.musicflow.playback.effects.TrackLoudnessMeter
import com.google.common.truth.Truth.assertThat
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.log10
import kotlin.math.sin

@androidx.annotation.OptIn(androidx.media3.common.util.UnstableApi::class)
class TrackLoudnessMeterTest {
    private val rate = 48_000
    private fun meter() = TrackLoudnessMeter().apply {
        configure(AudioProcessor.AudioFormat(rate, 2, C.ENCODING_PCM_16BIT))
        flush(AudioProcessor.StreamMetadata.DEFAULT)
    }

    /** Plays a 1 kHz stereo sine; true when every byte came out unchanged. */
    private fun play(m: TrackLoudnessMeter, amplitude: Double, seconds: Int): Boolean {
        var t = 0L
        var same = true
        repeat(seconds * 10) {
            val buf = ByteBuffer.allocateDirect(4_800 * 4).order(ByteOrder.LITTLE_ENDIAN)
            repeat(4_800) { val v = (amplitude * sin(2 * PI * 1000 * t++ / rate) * 32767).toInt().toShort(); buf.putShort(v); buf.putShort(v) }
            buf.flip()
            val expected = buf.duplicate()
            m.queueInput(buf)
            same = same && m.output == expected && !buf.hasRemaining()
        }
        return same
    }

    /** Loudness of that sine: both channels add up; K-weighting is about +0.7 − 0.69 dB at 1 kHz. */
    private fun lufs(amplitude: Double) = (20 * log10(amplitude)).toFloat()

    @Test fun findsTheSongsLevelAndLeavesTheAudioAlone() {
        val m = meter().apply { start(null) }
        assertThat(m.levelLufs).isEqualTo(TrackLoudnessMeter.TYPICAL_LUFS.toFloat())
        assertThat(play(m, 0.7, 120)).isTrue()
        assertThat(m.levelLufs!!).isWithin(0.7f).of(lufs(0.7))
    }

    @Test fun quietIntroDoesNotRaiseTheVolume() {
        val m = meter().apply { start(null) }
        play(m, 0.03, 20) // about −30 LUFS
        assertThat(m.levelLufs!!).isWithin(0.1f).of(TrackLoudnessMeter.TYPICAL_LUFS.toFloat())
        assertThat(m.measuredMs).isEqualTo(0)
    }

    @Test fun seekingKeepsTheMeasurementAndANewSongForgetsIt() {
        val m = meter().apply { start(null) }
        play(m, 0.7, 60)
        val before = m.levelLufs!!
        m.flush(AudioProcessor.StreamMetadata.DEFAULT)
        play(m, 0.7, 1)
        assertThat(m.levelLufs!!).isWithin(0.2f).of(before)
        m.start(-16f)
        assertThat(m.levelLufs).isEqualTo(-16f)
        play(m, 0.158, 5) // −16 LUFS
        assertThat(m.levelLufs!!).isWithin(0.3f).of(-16f)
    }

    @Test fun measuresNothingWhenStopped() {
        val m = meter()
        assertThat(play(m, 0.7, 5)).isTrue()
        assertThat(m.levelLufs).isNull()
    }
}
