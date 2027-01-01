package playground.hoerhilfe

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Macht Sprache lauter und deutlicher: Rumpeln weg, Höhen (Konsonanten) anheben, verstärken,
 * Lautes zusammendrücken und zum Schluss hart begrenzen. Reines Kotlin, damit es ohne Handy testbar ist.
 */
class VoiceBooster(private val sampleRate: Int) {

    @Volatile var gainDecibel = 12f
    @Volatile var clarityDecibel = 8f
    @Volatile var multibandEnabled = false
    @Volatile var silenceReduced = true
    /**
     * Um wie viel dB VoiceEraser den Ton gerade leiser gemacht hat. Der Verstärker hebt Leises an und holte die eigene Stimme sonst zurück: Von
     * 6 dB blieben am Ohr 2, von 17 nur 5 bis 7. Darum verstärkt er so, als wäre nichts entfernt worden.
     */
    var removedDecibel = 0f

    private val rumbleFilter = Biquad().apply { setHighPass(sampleRate, 120.0) }
    private val clarityFilter = Biquad()
    private var appliedClarity = Float.NaN
    private var smoothedGain = 0.0
    private var loudness = 0.0
    private var peak = 0.0
    private val silenceReducer = SilenceReducer(sampleRate)
    private var cleaned = DoubleArray(0)
    private var silenceFactors = DoubleArray(0)
    private val multiband = MultibandCompressor(sampleRate)
    // Gleiten zwischen 0 und 1, damit es beim Umschalten nicht knackt.
    private var multibandShare = 0.0

    private val gainStep = smoothing(0.05)
    private val attackStep = smoothing(0.005)
    private val releaseStep = smoothing(0.1)
    private val peakDecay = 1 - smoothing(0.05)

    fun process(samples: ShortArray) {
        val clarity = clarityDecibel
        if (clarity != appliedClarity) {
            clarityFilter.setHighShelf(sampleRate, 2000.0, clarity.toDouble())
            appliedClarity = clarity
        }
        val targetGain = decibelToFactor(gainDecibel.toDouble())
        val removed = decibelToFactor(removedDecibel.coerceIn(0f, MOST_REMOVED).toDouble())
        if (cleaned.size != samples.size) {
            cleaned = DoubleArray(samples.size)
            silenceFactors = DoubleArray(samples.size)
        }
        for (index in samples.indices) cleaned[index] = rumbleFilter.next(samples[index] / FULL_SCALE)
        silenceReducer.measure(cleaned, silenceFactors, silenceReduced)
        for (index in samples.indices) {
            smoothedGain += gainStep * (targetGain - smoothedGain)
            val filtered = clarityFilter.next(cleaned[index])
            val boosted = filtered * smoothedGain
            val single = boosted * compressorGain(abs(boosted) * removed)
            // Beide Wege laufen immer mit, so ist der Vergleich beim Umschalten sofort eingeschwungen.
            multibandShare += gainStep * ((if (multibandEnabled) 1.0 else 0.0) - multibandShare)
            val compressed = (single + multibandShare * (multiband.next(boosted * removed) / removed - single)) * silenceFactors[index]
            // peak ist nie kleiner als der aktuelle Wert, deshalb bleibt die Ausgabe immer unter CEILING.
            peak = max(abs(compressed), max(peak * peakDecay, 1e-20))
            val limited = compressed * min(1.0, CEILING / max(peak, 1e-9))
            samples[index] = (limited * FULL_SCALE).toInt().toShort()
        }
    }

    private fun compressorGain(level: Double): Double {
        loudness += (if (level > loudness) attackStep else releaseStep) * (level - loudness) + 1e-20
        if (loudness <= COMPRESS_ABOVE) return 1.0
        return (loudness / COMPRESS_ABOVE).pow(1 / COMPRESS_RATIO - 1)
    }

    private fun smoothing(seconds: Double) = 1 - exp(-1 / (seconds * sampleRate))

    companion object {
        const val FULL_SCALE = 32768.0
        /** Lauter als -6 dBFS wird es nie, egal was die Regler sagen. */
        val CEILING = decibelToFactor(-6.0)
        private val COMPRESS_ABOVE = decibelToFactor(-24.0)
        private const val COMPRESS_RATIO = 3.0
        private const val MOST_REMOVED = 40f

        fun decibelToFactor(decibel: Double) = 10.0.pow(decibel / 20)
        fun factorToDecibel(factor: Double) = 20 * log10(max(factor, 1e-9))
    }
}

/** Filter zweiter Ordnung nach dem „Audio EQ Cookbook“ von Robert Bristow-Johnson. */
internal class Biquad {
    private var feedForward0 = 1.0
    private var feedForward1 = 0.0
    private var feedForward2 = 0.0
    private var feedBack1 = 0.0
    private var feedBack2 = 0.0
    private var memory1 = 0.0
    private var memory2 = 0.0

    fun next(input: Double): Double {
        val output = feedForward0 * input + memory1
        memory1 = flush(feedForward1 * input - feedBack1 * output + memory2)
        memory2 = flush(feedForward2 * input - feedBack2 * output)
        return output
    }

    // Bei Stille klingt der Filter endlos aus. Mit so winzigen (denormalen) Zahlen rechnen Prozessoren
    // vielfach langsamer, deshalb unhörbar Kleines auf null setzen.
    private fun flush(value: Double) = if (abs(value) < 1e-20) 0.0 else value

    fun setLowPass(sampleRate: Int, frequency: Double) {
        val angle = 2 * PI * frequency / sampleRate
        val width = sin(angle) / sqrt(2.0)
        val cosine = cos(angle)
        setNormalized(
            (1 - cosine) / 2, 1 - cosine, (1 - cosine) / 2,
            1 + width, -2 * cosine, 1 - width,
        )
    }

    fun setHighPass(sampleRate: Int, frequency: Double) {
        val angle = 2 * PI * frequency / sampleRate
        val width = sin(angle) / sqrt(2.0)
        val cosine = cos(angle)
        setNormalized(
            (1 + cosine) / 2, -(1 + cosine), (1 + cosine) / 2,
            1 + width, -2 * cosine, 1 - width,
        )
    }

    fun setLowShelf(sampleRate: Int, frequency: Double, decibel: Double) {
        val amplitude = 10.0.pow(decibel / 40)
        val angle = 2 * PI * frequency / sampleRate
        val cosine = cos(angle)
        val width = 2 * sqrt(amplitude) * sin(angle) / sqrt(2.0)
        setNormalized(
            amplitude * ((amplitude + 1) - (amplitude - 1) * cosine + width),
            2 * amplitude * ((amplitude - 1) - (amplitude + 1) * cosine),
            amplitude * ((amplitude + 1) - (amplitude - 1) * cosine - width),
            (amplitude + 1) + (amplitude - 1) * cosine + width,
            -2 * ((amplitude - 1) + (amplitude + 1) * cosine),
            (amplitude + 1) + (amplitude - 1) * cosine - width,
        )
    }

    fun setHighShelf(sampleRate: Int, frequency: Double, decibel: Double) {
        val amplitude = 10.0.pow(decibel / 40)
        val angle = 2 * PI * frequency / sampleRate
        val cosine = cos(angle)
        val width = 2 * sqrt(amplitude) * sin(angle) / sqrt(2.0)
        setNormalized(
            amplitude * ((amplitude + 1) + (amplitude - 1) * cosine + width),
            -2 * amplitude * ((amplitude - 1) + (amplitude + 1) * cosine),
            amplitude * ((amplitude + 1) + (amplitude - 1) * cosine - width),
            (amplitude + 1) - (amplitude - 1) * cosine + width,
            2 * ((amplitude - 1) - (amplitude + 1) * cosine),
            (amplitude + 1) - (amplitude - 1) * cosine - width,
        )
    }

    private fun setNormalized(
        forward0: Double, forward1: Double, forward2: Double,
        back0: Double, back1: Double, back2: Double,
    ) {
        feedForward0 = forward0 / back0
        feedForward1 = forward1 / back0
        feedForward2 = forward2 / back0
        feedBack1 = back1 / back0
        feedBack2 = back2 / back0
    }
}
