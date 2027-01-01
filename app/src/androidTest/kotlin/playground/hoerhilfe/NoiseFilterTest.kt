package playground.hoerhilfe

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Schickt verrauschte Sprache durch das echte Netz und vergleicht mit der sauberen Aufnahme. */
@RunWith(AndroidJUnit4::class)
class NoiseFilterTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()

    private fun readRecording(name: String): ShortArray {
        val bytes = instrumentation.context.assets.open(name).use { it.readBytes() }
        val headerBytes = 44
        return ShortArray((bytes.size - headerBytes) / 2).also {
            ByteBuffer.wrap(bytes, headerBytes, it.size * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it)
        }
    }

    /** Ähnlichkeit mit der sauberen Aufnahme in einem Fenster, Ausgabe um delay Samples zurückgeschoben. */
    private fun correlation(clean: ShortArray, output: ShortArray, window: Int, delay: Int): Double {
        var product = 0.0
        var cleanEnergy = 0.0
        var outputEnergy = 1.0
        for (index in window until window + WINDOW) {
            val expected = clean[index].toDouble()
            val actual = output[index + delay].toDouble()
            product += expected * actual
            cleanEnergy += expected * expected
            outputEnergy += actual * actual
        }
        return product / sqrt(cleanEnergy * outputEnergy)
    }

    private fun level(samples: ShortArray, start: Int, length: Int) =
        sqrt((start until start + length).sumOf { samples[it].toDouble() * samples[it] } / length)

    @Test fun removesNoiseWithSteadyDelay() = checkFilter(quietSpeech = false, quick = true)

    @Test fun fallbackRemovesNoiseWithSteadyDelay() = checkFilter(quietSpeech = false, quick = false)

    @Test fun opensAFilterThatRuns() = NoiseFilter.open(instrumentation.targetContext, quick = true).run {
        process(ShortArray(frameSize), true)
        assertTrue(delayMilliseconds == 10 || delayMilliseconds == 30)
        release()
    }

    @Test fun quietSpeechHelpKeepsQuality() = checkFilter(quietSpeech = true, quick = true)

    private fun checkFilter(quietSpeech: Boolean, quick: Boolean) {
        val clean = readRecording("sprache_sauber.wav")
        val noisy = readRecording("sprache_verrauscht.wav")
        val filter = NoiseFilter(instrumentation.targetContext, quick)
        assertEquals(480, filter.frameSize)
        filter.setSuppression(100f)
        val output = ShortArray(noisy.size)
        val start = System.nanoTime()
        for (offset in 0..noisy.size - filter.frameSize step filter.frameSize) {
            val frame = noisy.copyOfRange(offset, offset + filter.frameSize)
            filter.process(frame, quietSpeech)
            frame.copyInto(output, offset)
        }
        val computeMilliseconds = (System.nanoTime() - start) / 1e6 / (noisy.size / filter.frameSize)
        filter.release()

        // Zum Anhören und Nachmessen: adb exec-out run-as playground.hoerhilfe cat files/gefiltert.raw
        val outputBytes = ByteBuffer.allocate(output.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        outputBytes.asShortBuffer().put(output)
        instrumentation.targetContext.openFileOutput("gefiltert.raw", 0).use { it.write(outputBytes.array()) }

        val delay = filter.delayMilliseconds * 48
        val loudWindows = (SETTLING until clean.size - MAXIMUM_DELAY - WINDOW step WINDOW)
            .filter { level(clean, it, WINDOW) > 500 }
        // Springt die Verzögerung mitten im Satz, passt ein Teil der Fenster plötzlich an anderer Stelle besser.
        val jumping = loudWindows.count { window ->
            val best = (0..MAXIMUM_DELAY step 8).maxBy { correlation(clean, output, window, it) }
            abs(best - delay) > 96
        }
        val similarity = loudWindows.map { correlation(clean, output, it, delay) }.average()
        // In der ersten Sekunde spricht niemand.
        val pauseReduction = 20 * log10(level(noisy, 14400, 28800) / max(level(output, 14400, 28800), 0.5))
        Log.i("NoiseFilterTest", "schnell=$quick Hilfe=$quietSpeech jumping=$jumping/${loudWindows.size} similarity=$similarity " +
            "pauseReduction=${pauseReduction}dB compute=${computeMilliseconds}ms")
        assertEquals("Fenster mit falscher Verzögerung", 0, jumping)
        assertTrue("Ähnlichkeit $similarity", similarity > 0.9)
        assertTrue("Dämpfung in Pausen $pauseReduction dB", pauseReduction > 20)
    }

    /** Weniger dämpfen soll klingen wie beim Netz selbst, die Stimmerkennung aber immer dasselbe hören. */
    @Test fun recognitionHearsTheSameAtEverySetting() {
        val noisy = readRecording("sprache_verrauscht.wav")
        val strong = NoiseFilter(instrumentation.targetContext, quick = false).apply { setSuppression(100f) }
        val gentle = NoiseFilter(instrumentation.targetContext, quick = false).apply { setSuppression(20f) }
        val loaded = java.util.concurrent.CountDownLatch(1)
        val network = com.rikorose.deepfilternet.NativeDeepFilterNet(instrumentation.targetContext)
        network.onModelLoaded { loaded.countDown() }
        loaded.await()
        network.setAttenuationLimit(20f)
        val buffer = ByteBuffer.allocateDirect(960).order(ByteOrder.LITTLE_ENDIAN)
        var different = 0
        var error = 0.0
        var expected = 1.0
        for (offset in 0..noisy.size - 480 step 480) {
            val first = noisy.copyOfRange(offset, offset + 480)
            val second = first.copyOf()
            val direct = first.copyOf()
            strong.process(first, false)
            gentle.process(second, false)
            different += first.indices.count { first[it] != gentle.voiceOnly[it] }
            buffer.clear()
            buffer.asShortBuffer().put(direct)
            network.processFrame(buffer)
            buffer.rewind()
            buffer.asShortBuffer().get(direct)
            if (offset < SETTLING) continue
            for (index in direct.indices) {
                error += (direct[index] - second[index]).toDouble().let { it * it }
                expected += direct[index].toDouble() * direct[index]
            }
        }
        strong.release()
        gentle.release()
        network.release()
        Log.i("NoiseFilterTest", "anders=$different Abweichung=${10 * log10(error / expected)} dB")
        assertEquals(0, different)
        assertTrue("Abweichung ${10 * log10(error / expected)} dB", error < expected / 1000)
    }

    private companion object {
        const val SETTLING = 24000
        const val WINDOW = 9600
        const val MAXIMUM_DELAY = 4800
    }
}
