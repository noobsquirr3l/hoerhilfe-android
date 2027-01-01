package playground.hoerhilfe

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertTrue
import org.junit.Test

class QuietSpeechHelperTest {
    /** Statt des Netzes nur dessen Verzögerung: Dann muss genau das Original herauskommen. */
    @Test fun volumeIsRestoredExactlyAndNothingClips() {
        val helper = QuietSpeechHelper(480, 1440)
        val waiting = ArrayDeque<Short>(List(1440) { 0 })
        val input = ShortArray(48000 * 6) { index ->
            val loudness = if (index / 48000 % 2 == 0) 60.0 else 15000.0 // leise und laut im Wechsel
            (loudness * sin(2 * PI * 300 * index / 48000)).toInt().toShort()
        }
        val output = mutableListOf<Short>()
        for (first in input.indices step 480) {
            val frame = input.copyOfRange(first, first + 480)
            // Mitten im Ton ausschalten darf auch nicht knacken.
            helper.before(frame, enabled = first < 48000 * 5)
            waiting.addAll(frame.toList())
            val delayed = ShortArray(480) { waiting.removeFirst() }
            helper.after(delayed)
            output += delayed.toList()
        }
        val worst = (1440 until input.size).maxOf { abs(output[it] - input[it - 1440]) }
        assertTrue("größte Abweichung $worst", worst <= 2)
    }

    @Test fun quietSoundsReachTheNetworkLouder() {
        val helper = QuietSpeechHelper(480, 1440)
        val frame = ShortArray(480) { if (it % 2 == 0) 100 else -100 }
        helper.before(frame, enabled = true)
        assertTrue(frame.last().toInt() == -1000)
    }
}
