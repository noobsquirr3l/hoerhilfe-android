package playground.hoerhilfe

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Random
import kotlin.math.log10
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Lässt das Netz einen leisen Fernseher durch? Dateien aus werkzeuge/baue_fernsehen.py nach /data/local/tmp/fernsehen. */
class TelevisionFilterTest {
    private val folder = File("/data/local/tmp/fernsehen")
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    /** Verlust in dB je Sekunde. */
    private fun loss(input: ShortArray, quietSpeech: Boolean): List<Double> {
        val filter = NoiseFilter(context).apply { setSuppression(60f) }
        val losses = (0 until input.size / 48000).map { second ->
            var before = 1.0
            var after = 1.0
            for (first in second * 48000 until (second + 1) * 48000 step 480) {
                val samples = input.copyOfRange(first, first + 480)
                before += samples.sumOf { it.toDouble() * it }
                filter.process(samples, quietSpeech)
                after += samples.sumOf { it.toDouble() * it }
            }
            10 * log10(before / after)
        }
        filter.release()
        return losses
    }

    @Test fun quietTelevisionPasses() {
        assumeTrue(folder.isDirectory)
        for (name in listOf("05", "13", "18", "21")) {
            val bytes = File(folder, "${name}_gespraech.raw").readBytes()
            val input = ShortArray(48000 * 20)
            ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(input)
            for (quietSpeech in listOf(false, true)) {
                val losses = loss(input, quietSpeech).drop(3) // davor ist Stille
                Log.i("TV", "$name Hilfe=$quietSpeech: ${losses.joinToString(" ") { "%.0f".format(it) }}")
                if (quietSpeech) assertTrue("$name: $losses", losses.average() < 7)
            }
        }
    }

    @Test fun roomNoiseIsStillRemoved() {
        val random = Random(1)
        val results = mutableListOf<Double>()
        for (level in listOf(-62.0, -52.0, -42.0)) for (quietSpeech in listOf(false, true)) {
            val size = VoiceBooster.decibelToFactor(level) * 32768
            var smooth = 0.0
            // Dumpfes Rauschen wie von einem Lüfter
            val input = ShortArray(48000 * 6) { smooth += 0.1 * (random.nextGaussian() * size * 4.4 - smooth); smooth.toInt().toShort() }
            val losses = loss(input, quietSpeech).drop(2)
            Log.i("TV", "Lüfter $level dB Hilfe=$quietSpeech: ${losses.joinToString(" ") { "%.0f".format(it) }}")
            results += losses.average()
        }
        assertTrue("$results", results.all { it > 15 })
    }
}
