package playground.hoerhilfe

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.log10
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeEsserTest {
    private val speech = File("src/androidTest/assets/sprache_sauber.wav").readBytes().let { bytes ->
        ShortArray((bytes.size - 44) / 2).also { ByteBuffer.wrap(bytes, 44, it.size * 2).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(it) }
    }

    /** Je Häppchen von 10 ms die Energie unter und über 4 kHz. */
    private fun bands(samples: ShortArray): List<Pair<Double, Double>> {
        val split = Crossover(48000, 4000.0)
        return samples.toList().chunked(480).map { part ->
            var low = 1e-12
            var high = 1e-12
            for (sample in part) { split.split(sample / 32768.0); low += split.low * split.low; high += split.high * split.high }
            low to high
        }
    }

    @Test fun softensOnlyTheHissing() {
        val raw = bands(speech)
        val loudest = raw.maxOf { it.first + it.second }
        val hissing = raw.indices.filter { raw[it].second > 1.5 * raw[it].first && raw[it].second > loudest * 1e-4 }
        val vowels = raw.indices.filter { raw[it].first > 20 * raw[it].second && raw[it].first > loudest * 1e-2 }
        val boosted = speech.copyOf().also { VoiceBooster(48000).apply { multibandEnabled = true }.process(it) }
        val before = bands(boosted)
        val softer = listOf(0f, 3f, 6f, 9f, 12f).map { wanted ->
            val after = bands(boosted.copyOf().also { DeEsser(48000).apply { softerDecibel = wanted }.process(it) })
            val vowel = vowels.map { 10 * log10(before[it].first / after[it].first) }.average()
            assertEquals("Vokale bei $wanted", 0.0, vowel, 0.3)
            hissing.map { 10 * log10(before[it].second / after[it].second) }.average()
        }
        println("ss leiser bei 0, 3, 6, 9, 12: $softer")
        assertEquals("0 ist aus", 0.0, softer[0], 0.3)
        assertEquals("so für gut befunden", 5.85, softer[2], 0.1)
        for ((less, more) in softer.zipWithNext()) assertTrue("$softer", more > less + 1)
    }

    @Test fun neverLouderThanTheCeiling() {
        val samples = ShortArray(48000) { if (it < 9600) 0 else if (it / 4 % 2 == 0) 16384 else -16384 }
        DeEsser(48000).process(samples)
        assertTrue(samples.maxOf { abs(it.toInt()) } <= VoiceBooster.CEILING * 32768)
    }
}
