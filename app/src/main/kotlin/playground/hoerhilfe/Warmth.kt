package playground.hoerhilfe

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min

/**
 * Klangregler ganz am Ende, wenn alles andere fertig gerechnet ist: hebt nur die tiefen Töne an.
 * Danach begrenzt er noch einmal, damit es trotz Anhebung nie lauter wird als VoiceBooster.CEILING.
 */
class Warmth(private val sampleRate: Int) {
    private val shelf = Biquad()
    private var applied = 0f
    private var peak = 0.0
    private val peakDecay = exp(-1 / (0.05 * sampleRate))

    fun process(samples: ShortArray, decibel: Float) {
        if (decibel != applied) {
            // In kleinen Schritten, sonst knackt es beim Schieben.
            applied = if (abs(decibel - applied) <= STEP) decibel else if (decibel > applied) applied + STEP else applied - STEP
            shelf.setLowShelf(sampleRate, FREQUENCY, applied.toDouble())
        }
        for (index in samples.indices) {
            val input = samples[index] / VoiceBooster.FULL_SCALE
            // Läuft auch bei 0 dB mit, damit der Filter beim Aufdrehen eingeschwungen ist.
            val warmed = shelf.next(input)
            peak = max(abs(warmed), peak * peakDecay)
            if (applied == 0f) continue
            samples[index] = (warmed * min(1.0, VoiceBooster.CEILING / max(peak, 1e-9)) * VoiceBooster.FULL_SCALE).toInt().toShort()
        }
    }

    private companion object {
        /** Darunter liegt die Grundstimme, darüber die Vokale und Konsonanten. */
        const val FREQUENCY = 350.0
        const val STEP = 0.5f
    }
}
