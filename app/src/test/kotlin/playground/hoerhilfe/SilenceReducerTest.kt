package playground.hoerhilfe

import java.util.Random
import kotlin.math.sqrt
import org.junit.Assert.assertTrue
import org.junit.Test

class SilenceReducerTest {
    private val sampleRate = 48000

    private fun hiss(level: Double, size: Int, random: Random = Random(1)) =
        DoubleArray(size) { random.nextGaussian() * VoiceBooster.decibelToFactor(level) * 32768 }

    private fun decibel(samples: List<Short>) =
        VoiceBooster.factorToDecibel(sqrt(samples.sumOf { it.toDouble() * it } / samples.size) / 32768)

    /** Verarbeitet in Häppchen von 10 ms, wie in der App. */
    private fun boosted(input: DoubleArray, reduced: Boolean, multiband: Boolean = false): List<Short> {
        val booster = VoiceBooster(sampleRate).apply {
            gainDecibel = 24f; clarityDecibel = 17f; silenceReduced = reduced; multibandEnabled = multiband
        }
        return input.toList().chunked(480).filter { it.size == 480 }.flatMap { part ->
            ShortArray(480) { part[it].toInt().toShort() }.also { booster.process(it) }.toList()
        }
    }

    private fun speech(): DoubleArray {
        val bytes = java.io.File("src/androidTest/assets/clean_freesound_33711.wav").readBytes()
        val samples = ShortArray((bytes.size - 44) / 2)
        java.nio.ByteBuffer.wrap(bytes, 44, samples.size * 2).order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        return DoubleArray(samples.size) { samples[it].toDouble() }
    }

    @Test fun amplifiedHissGetsQuiet() {
        for (level in listOf(-80.0, -70.0, -60.0)) for (multiband in listOf(false, true)) {
            val input = hiss(level, sampleRate * 8)
            val before = decibel(boosted(input, false, multiband).takeLast(sampleRate))
            val after = decibel(boosted(input, true, multiband).takeLast(sampleRate))
            println("Rauschen $level dB, Mehrband=$multiband: vorher $before, nachher $after")
            assertTrue("$level: $before -> $after", before - after > 15)
        }
    }

    @Test fun speechAfterSilenceStaysComplete() {
        val loud = speech()
        val speechLevel = VoiceBooster.factorToDecibel(sqrt(loud.sumOf { it * it } / loud.size) / 32768)
        for (wanted in listOf(-30.0, -40.0, -50.0)) for (noise in listOf(-80.0, -70.0)) {
            val factor = VoiceBooster.decibelToFactor(wanted - speechLevel)
            val pause = sampleRate * 6
            val input = hiss(noise, pause + loud.size)
            for (index in loud.indices) input[pause + index] += loud[index] * factor
            val plain = boosted(input, false).drop(pause).chunked(960)
            val reduced = boosted(input, true).drop(pause).chunked(960)
            val clean = loud.toList().chunked(960).map { part ->
                VoiceBooster.factorToDecibel(sqrt(part.sumOf { it * it } / part.size) * factor / 32768)
            }
            // Alles, was höchstens 25 dB leiser als die lauteste Stelle ist, zählt als Sprache.
            val spoken = plain.indices.filter { clean[it] > clean.max() - 25 }
            val losses = spoken.map { decibel(plain[it]) - decibel(reduced[it]) }
            val audible = losses.count { it > 3 }
            println("Sprache $wanted dB, Rauschen $noise dB: im Schnitt ${losses.average()} dB leiser, $audible von ${losses.size} Stücken über 3 dB")
            assertTrue("$wanted/$noise: ${losses.average()}", losses.average() < 1 && audible <= losses.size / 20)
        }
    }

    @Test fun loudRoomIsNotTreatedAsSilence() {
        val input = hiss(-40.0, sampleRate * 8)
        val change = decibel(boosted(input, false).takeLast(sampleRate)) - decibel(boosted(input, true).takeLast(sampleRate))
        assertTrue("$change", change < 0.5)
    }
}
