package playground.hoerhilfe

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sin
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WarmthTest {
    private fun tone(frequency: Double, amplitude: Double, start: Int) =
        ShortArray(480) { (amplitude * 32768 * sin(2 * PI * frequency * (start + it) / 48000)).toInt().toShort() }

    /** Um wie viel dB ein Ton lauter wird, sobald sich alles eingeschwungen hat. */
    private fun change(frequency: Double, decibel: Float): Double {
        val warmth = Warmth(48000)
        var before = 0.0
        var after = 0.0
        for (frame in 0 until 200) {
            val samples = tone(frequency, 0.05, frame * 480)
            if (frame >= 100) before += samples.sumOf { it.toDouble() * it }
            warmth.process(samples, decibel)
            if (frame >= 100) after += samples.sumOf { it.toDouble() * it }
        }
        return 10 * log10(after / before)
    }

    @Test fun zeroChangesNothing() {
        val samples = tone(200.0, 0.3, 0)
        val before = samples.copyOf()
        Warmth(48000).process(samples, 0f)
        assertArrayEquals(before, samples)
    }

    @Test fun raisesOnlyLowTones() {
        assertEquals(9.0, change(130.0, 9f), 1.0)
        assertEquals(0.0, change(2000.0, 9f), 0.5)
        assertEquals(0.0, change(5000.0, 9f), 0.3)
    }

    @Test fun neverLouderThanTheLimit() {
        val warmth = Warmth(48000)
        for (frame in 0 until 200) {
            val samples = tone(150.0, 0.5, frame * 480)
            warmth.process(samples, 12f)
            assertTrue(samples.all { abs(it.toInt()) <= VoiceBooster.CEILING * 32768 + 1 })
        }
    }
}
