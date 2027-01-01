package playground.hoerhilfe

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import kotlin.math.max
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Kommt am Ohr an, was entfernt wurde, oder holt der Verstärker es zurück? */
class WhatRemainsTest {
    private fun floats(file: File) = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().let { FloatArray(it.remaining()).also(it::get) }
    private fun level(sound: ShortArray, from: Double, to: Double): Double {
        var sum = 0.0
        for (index in (from * 48000).toInt() until (to * 48000).toInt()) sum += sound[index].toDouble() * sound[index]
        return 10 * log10(max(sum / ((to - from) * 48000), 1e-3))
    }

    @Test fun howMuchIsLeftAfterTheAmplifier() {
        val gold = File(System.getenv("GOLD") ?: "")
        assumeTrue(gold.resolve("eigene16.bin").exists())
        val assets = File("src/main/assets")
        val own = floats(gold.resolve("eigene16.bin"))
        // Nur der Träger, die ersten 5 s und dann weiter, auf 48 kHz
        val quiet = java.util.Random(1)
        val plain = ShortArray(own.size * 3) { place -> val at = place / 3; val next = minOf(at + 1, own.size - 1); val part = place % 3 / 3f
            ((own[at] * (1 - part) + own[next] * part + 0.0003f * quiet.nextGaussian().toFloat()) * 32768).toInt().coerceIn(-32768, 32767).toShort() }
        val recognizer = VoiceRecognizer(File("src/main/assets/stimmerkennung.onnx").readBytes())
        fun run(erase: Boolean, dim: Float, gain: Float, fixed: Float? = null): Triple<ShortArray, ShortArray, Float> {
            val eraser = VoiceEraser(assets.resolve("stimme_entfernen.onnx").readBytes(), floats(gold.resolve("abdruck.bin")), VoiceEraser.TRAINED_LEVEL, floats(assets.resolve("stimmen_skala.bin")))
            val booster = VoiceBooster(48000).apply { gainDecibel = gain }
            val dimmer = Dimmer(48000)
            val between = ShortArray(plain.size); val after = ShortArray(plain.size); var shown = 0f
            for (start in 0..plain.size - 480 step 480) {
                val frame = plain.copyOfRange(start, start + 480)
                var dimming = 0f
                if (fixed != null) for (index in frame.indices) frame[index] = (frame[index] * VoiceBooster.decibelToFactor(-fixed.toDouble())).toInt().toShort()
                if (erase) { eraser.process(frame); eraser.board.work(recognizer); dimming = eraser.extraDimming(dim) }
                frame.copyInto(between, start)
                booster.removedDecibel = if (erase) eraser.removedDecibel else fixed ?: 0f
                booster.process(frame); dimmer.process(frame, dimming)
                frame.copyInto(after, start)
                if (start / 480 == 480) shown = eraser.shownRemovedDecibel
            }
            return Triple(between, after, shown)
        }
        for (gain in listOf(12f, 24f)) {
            val none = run(false, 0f, gain)
            fun report(name: String, one: Triple<ShortArray, ShortArray, Float>) = println("verstärkung $gain $name: " + listOf(0.2 to 1.5, 1.5 to 4.8, 9.2 to 19.5).joinToString { (from, to) ->
                "%.1f s: Netz %.1f dB, am Ohr %.1f dB".format(from, level(none.first, from, to) - level(one.first, from, to), level(none.second, from, to) - level(one.second, from, to)) } + " | angezeigt %.0f".format(one.third))
            for (dim in listOf(0f, 10f, 30f)) report("Netz, Leiser $dim", run(true, dim, gain))
            for (fixed in listOf(6f, 10f, 17f)) run(false, 0f, gain, fixed).let { one ->
                report("fest $fixed dB", one)
                assertTrue(level(none.second, 1.5, 4.8) - level(one.second, 1.5, 4.8) > fixed - 1.5)
            }
        }
    }
}
