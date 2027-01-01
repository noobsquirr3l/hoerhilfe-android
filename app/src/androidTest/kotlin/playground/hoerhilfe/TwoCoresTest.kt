package playground.hoerhilfe

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Auf zwei Kernen muss dasselbe herauskommen wie auf einem, nur ein Häppchen später. */
@RunWith(AndroidJUnit4::class)
class TwoCoresTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    private val noisy = instrumentation.context.assets.open("sprache_verrauscht.wav").use { it.readBytes() }.let { bytes ->
        ShortArray((bytes.size - 44) / 2 / FRAME * FRAME).also {
            ByteBuffer.wrap(bytes, 44, it.size * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it)
        }
    }

    private fun play(effort: Effort, withNet: Boolean): ShortArray {
        val filter = NoiseFilter.open(context, effort.quickFilter)
        val ownVoice = OwnVoice(context, filter.delayMilliseconds, slowPhone = effort == Effort.LIGHT_FILTER)
        val output = ShortArray(noisy.size)
        var erasedFrames = 0
        var filterSum = 0f
        var netSum = 0f
        var soundSum = 0f
        try {
            AudioEngine.Processing(filter, ownVoice, effort).use { processing ->
                if (withNet) {
                    val silent = ShortArray(FRAME)
                    repeat(3000) {
                        if (!processing.erased) {
                            silent.fill(0)
                            processing.process(silent, true)
                            Thread.sleep(10)
                        }
                    }
                }
                // Auf zwei Kernen geht ein leeres Häppchen voraus; der Verstärker soll beide Male gleich eingeschwungen sein.
                if (!withNet && !effort.twoCores) processing.process(ShortArray(FRAME), false)
                val start = System.nanoTime()
                for (offset in noisy.indices step FRAME) {
                    val frame = noisy.copyOfRange(offset, offset + FRAME)
                    processing.process(frame, true)
                    if (processing.erased) erasedFrames++
                    filterSum += processing.filterMilliseconds
                    netSum += ownVoice.eraseMilliseconds ?: 0f
                    soundSum += processing.soundMilliseconds
                    frame.copyInto(output, offset)
                }
                val frames = noisy.size / FRAME
                Log.i("TwoCoresTest", "$effort Netz=$withNet: ${(System.nanoTime() - start) / 1e6 / frames} ms je Häppchen, " +
                    "im Mittel Filter ${filterSum / frames}, Netz ${netSum / frames}, DSP ${soundSum / frames}, Erkennung ${ownVoice.computeMilliseconds}, schnelle Kerne ${processing.onFastCores}")
                if (withNet) assertTrue("$erasedFrames von $frames", erasedFrames == frames)
            }
        } finally {
            ownVoice.stop()
            filter.release()
        }
        return output
    }

    @Test fun trialRunDecidesOnceAndIsRemembered() {
        context.getSharedPreferences("aufwand", 0).edit().clear().commit()
        val start = System.nanoTime()
        val chosen = EffortMemory(context).fitting()
        val afterwards = System.nanoTime()
        assertTrue(chosen.effort.twoCores)
        assertTrue(chosen.effort == EffortMemory(context).fitting().effort)
        Log.i("TwoCoresTest", "Probelauf ${chosen.effort}, zu langsam ${chosen.tooSlow}, in ${(afterwards - start) / 1e6} ms, " +
            "danach ${(System.nanoTime() - afterwards) / 1e6} ms")
    }

    /** Der Probelauf taugt nur, wenn der Rauschfilter an seiner künstlichen Stimme so lange rechnet wie an echter Sprache. */
    @Test fun trialVoiceIsAsMuchWorkAsSpeech() {
        for (quick in listOf(true, false)) {
            fun time(next: (Int, ShortArray) -> Unit): Double {
                val filter = NoiseFilter(context, quick)
                val frame = ShortArray(FRAME)
                var sum = 0L
                for (round in 0 until 400) {
                    next(round, frame)
                    val start = System.nanoTime()
                    filter.process(frame, false)
                    if (round >= 100) sum += System.nanoTime() - start
                }
                filter.release()
                return sum / 300 / 1e6
            }
            val speech = time { round, frame -> noisy.copyInto(frame, 0, (100 + round) * FRAME, (101 + round) * FRAME) }
            val voice = TrialVoice(quick)
            val artificial = time { _, frame -> voice.next(frame) }
            Log.i("TwoCoresTest", "schnell=$quick: Sprache $speech ms, künstliche Stimme $artificial ms")
            assertTrue("$artificial statt $speech", artificial > 0.85 * speech)
        }
    }

    @Test fun sameSoundWithoutTheNet() {
        val erase = Settings.eraseOwnVoice
        val dim = Settings.dimOwnVoice
        Settings.eraseOwnVoice = false
        Settings.dimOwnVoice = false
        try {
            val one = play(Effort.ONE_CORE, withNet = false)
            val two = play(Effort.TWO_CORES, withNet = false)
            assertArrayEquals(one.copyOfRange(0, one.size - FRAME), two.copyOfRange(FRAME, two.size))
        } finally {
            Settings.eraseOwnVoice = erase
            Settings.dimOwnVoice = dim
        }
    }

    /** Mit Netz nicht auf den Wert genau: Der Bordcomputer hört nebenher zu und ist mal etwas früher, mal später fertig. */
    @Test fun sameSoundWithTheNet() {
        val fingerprint = VoiceRecognizer.normalize(FloatArray(192) { sin(it * 1.7f) })
        VoiceProfileStore(context).save(VoiceProfile(fingerprint, -30f, 150f, 0.6f, fingerprint, 20f))
        val erase = Settings.eraseOwnVoice
        val dim = Settings.dimOwnVoice
        Settings.eraseOwnVoice = true
        Settings.dimOwnVoice = true
        try {
            val one = play(Effort.ONE_CORE, withNet = true)
            for (effort in listOf(Effort.TWO_CORES, Effort.LIGHT_FILTER)) {
                val two = play(effort, withNet = true)
                val shift = if (effort == Effort.TWO_CORES) FRAME else 3 * FRAME
                val similarity = similarity(one, two, shift)
                Log.i("TwoCoresTest", "$effort Ähnlichkeit $similarity")
                assertTrue("$effort: $similarity", similarity > if (effort == Effort.TWO_CORES) 0.97 else 0.85)
            }
        } finally {
            Settings.eraseOwnVoice = erase
            Settings.dimOwnVoice = dim
        }
    }

    private fun similarity(one: ShortArray, two: ShortArray, shift: Int): Double {
        var product = 0.0
        var first = 1.0
        var second = 1.0
        for (index in FRAME * 100 until one.size - shift) {
            product += one[index].toDouble() * two[index + shift]
            first += one[index].toDouble() * one[index]
            second += two[index + shift].toDouble() * two[index + shift]
        }
        return product / sqrt(first * second)
    }

    private companion object {
        const val FRAME = 480
    }
}
