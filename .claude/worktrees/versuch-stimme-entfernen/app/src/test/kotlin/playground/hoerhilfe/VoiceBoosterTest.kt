package playground.hoerhilfe

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import kotlin.math.sqrt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceBoosterTest {
    private val sampleRate = 48000

    private fun tone(frequency: Double, amplitude: Double) = ShortArray(sampleRate) { index ->
        (amplitude * 32767 * sin(2 * PI * frequency * index / sampleRate)).toInt().toShort()
    }

    /** Pegeländerung in dB, gemessen in der zweiten Hälfte, wenn alles eingeschwungen ist. */
    private fun levelChange(frequency: Double, amplitude: Double, gain: Float, clarity: Float): Double {
        val samples = tone(frequency, amplitude)
        val before = level(samples)
        VoiceBooster(sampleRate).apply { gainDecibel = gain; clarityDecibel = clarity }.process(samples)
        return VoiceBooster.factorToDecibel(level(samples) / before)
    }

    private fun level(samples: ShortArray): Double {
        val settled = samples.drop(samples.size / 2)
        return sqrt(settled.sumOf { it.toDouble() * it } / settled.size)
    }

    @Test fun quietSpeechGetsTheChosenGain() = assertEquals(12.0, levelChange(500.0, 0.005, 12f, 0f), 0.5)

    @Test fun clarityLiftsHighNotLow() {
        assertEquals(10.0, levelChange(8000.0, 0.005, 0f, 10f), 0.7)
        assertEquals(0.0, levelChange(300.0, 0.005, 0f, 10f), 0.7)
    }

    @Test fun rumbleIsRemoved() = assertTrue(levelChange(30.0, 0.05, 0f, 0f) < -20)

    @Test fun loudSoundsGetLessGain() = assertTrue(levelChange(500.0, 0.3, 20f, 0f) < 8)

    /** Anteil einer Frequenz im eingeschwungenen Teil, in dB. */
    private fun levelAt(samples: ShortArray, frequency: Double): Double {
        var sinePart = 0.0
        var cosinePart = 0.0
        for (index in samples.size / 2 until samples.size) {
            val angle = 2 * PI * frequency * index / sampleRate
            sinePart += samples[index] * sin(angle)
            cosinePart += samples[index] * kotlin.math.cos(angle)
        }
        return VoiceBooster.factorToDecibel(sqrt(sinePart * sinePart + cosinePart * cosinePart) / samples.size * 4)
    }

    private fun boosted(input: ShortArray, multiband: Boolean) = input.copyOf().also {
        VoiceBooster(sampleRate).apply {
            gainDecibel = 0f; clarityDecibel = 0f; multibandEnabled = multiband
        }.process(it)
    }

    @Test fun multibandLiftsQuietConsonantNextToLoudVowel() {
        val vowel = tone(300.0, 0.3)
        val consonant = tone(6000.0, 0.003)
        val mixed = ShortArray(sampleRate) { (vowel[it] + consonant[it]).toShort() }
        val off = boosted(mixed, multiband = false)
        val on = boosted(mixed, multiband = true)
        val lift = levelAt(on, 6000.0) - levelAt(off, 6000.0)
        assertTrue("Konsonant $lift dB", lift > 8)
        val vowelChange = levelAt(on, 300.0) - levelAt(off, 300.0)
        assertTrue("Vokal $vowelChange dB", abs(vowelChange) < 5)
    }

    /** Lauter klingt immer besser; für einen fairen Vergleich muss echte Sprache ähnlich laut bleiben. */
    @Test fun multibandKeepsSpeechAboutEquallyLoud() {
        val bytes = java.io.File("src/androidTest/assets/clean_freesound_33711.wav").readBytes()
        val speech = ShortArray((bytes.size - 44) / 2)
        java.nio.ByteBuffer.wrap(bytes, 44, speech.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            .asShortBuffer().get(speech)
        fun processed(multiband: Boolean) = speech.copyOf().also {
            VoiceBooster(sampleRate).apply { multibandEnabled = multiband }.process(it)
        }
        // Zum Anhören und Nachmessen: build/hoerproben/*.raw, 48 kHz, 16 Bit, mono
        val folder = java.io.File("build/hoerproben").apply { mkdirs() }
        for ((name, multiband) in listOf("ohne" to false, "mehrband" to true)) {
            val samples = processed(multiband)
            val buffer = java.nio.ByteBuffer.allocate(samples.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN)
            buffer.asShortBuffer().put(samples)
            java.io.File(folder, "$name.raw").writeBytes(buffer.array())
        }
        // Der Unterschied muss in den Höhen echter Sprache auch wirklich zu hören sein.
        fun trebleLevels(samples: ShortArray): List<Double> {
            val filter = Biquad().apply { setHighPass(sampleRate, 4000.0) }
            return samples.map { filter.next(it.toDouble()) }.chunked(2400)
                .map { chunk -> VoiceBooster.factorToDecibel(sqrt(chunk.sumOf { it * it } / chunk.size)) }
        }
        val plainTreble = trebleLevels(processed(false))
        val spoken = plainTreble.indices.filter { plainTreble[it] > plainTreble.max() - 35 }
        val treble = trebleLevels(processed(true))
        val lift = spoken.map { treble[it] - plainTreble[it] }.average()
        assertTrue("Höhen nur $lift dB", lift > 2.5)
        val change = VoiceBooster.factorToDecibel(level(processed(true)) / level(processed(false)))
        assertTrue("Lautstärke $change dB", abs(change) < 3)
    }

    @Test fun neverLouderThanTheCeiling() {
        // Stille, dann schlagartig volle Lautstärke bei allen Reglern am Anschlag.
        val samples = ShortArray(sampleRate) { index ->
            if (index < 20000) 0 else if (index / 40 % 2 == 0) Short.MAX_VALUE else Short.MIN_VALUE
        }
        VoiceBooster(sampleRate).apply {
            gainDecibel = 30f; clarityDecibel = 20f; multibandEnabled = true
        }.process(samples)
        assertTrue(samples.maxOf { abs(it.toInt()) } <= VoiceBooster.CEILING * 32768)
    }
}
