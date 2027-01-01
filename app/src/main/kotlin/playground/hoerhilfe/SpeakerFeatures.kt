package playground.hoerhilfe

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.ln
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Wandelt Ton (16 kHz, -1 bis 1) in das Bild um, das die Stimmerkennung erwartet: alle 10 ms die Energie in
 * 80 Tonhöhen-Bereichen, wie im Sprachwerkzeug Kaldi. Nicht für mehrere Threads gleichzeitig.
 */
class SpeakerFeatures {
    private val window = DoubleArray(FRAME) { (0.5 - 0.5 * cos(2 * PI * it / (FRAME - 1))).pow(0.85) }
    private val cosines = DoubleArray(SPECTRUM / 2) { cos(2 * PI * it / SPECTRUM) }
    private val sines = DoubleArray(SPECTRUM / 2) { -sin(2 * PI * it / SPECTRUM) }
    private val realPart = DoubleArray(SPECTRUM)
    private val imaginaryPart = DoubleArray(SPECTRUM)
    private val bandWeights = buildBands()

    fun frameCount(sampleCount: Int) = if (sampleCount < FRAME) 0 else 1 + (sampleCount - FRAME) / HOP

    /** Zeilenweise: für jeden Zeitschritt BANDS Werte, je Bereich um den Mittelwert bereinigt. */
    fun compute(samples: FloatArray): FloatArray {
        val frames = frameCount(samples.size)
        val features = FloatArray(frames * BANDS)
        for (frame in 0 until frames) computeFrame(samples, frame * HOP, features, frame * BANDS)
        for (band in 0 until BANDS) {
            var sum = 0.0
            for (frame in 0 until frames) sum += features[frame * BANDS + band]
            val mean = (sum / frames).toFloat()
            for (frame in 0 until frames) features[frame * BANDS + band] -= mean
        }
        return features
    }

    private fun computeFrame(samples: FloatArray, start: Int, features: FloatArray, target: Int) {
        var mean = 0.0
        for (index in 0 until FRAME) mean += samples[start + index]
        mean /= FRAME
        var previous = samples[start] - mean
        for (index in 0 until FRAME) {
            val current = samples[start + index] - mean
            realPart[index] = (current - 0.97 * previous) * window[index]
            previous = current
        }
        realPart.fill(0.0, FRAME)
        imaginaryPart.fill(0.0)
        transform()
        for (band in 0 until BANDS) {
            val (firstBin, weights) = bandWeights[band]
            var energy = 0.0
            for (offset in weights.indices) {
                val bin = firstBin + offset
                energy += weights[offset] * (realPart[bin] * realPart[bin] + imaginaryPart[bin] * imaginaryPart[bin])
            }
            features[target + band] = ln(max(energy, 1.1920929e-7)).toFloat()
        }
    }

    /** Schnelle Fourier-Transformation, überschreibt realPart und imaginaryPart. */
    private fun transform() {
        var reversed = 0
        for (index in 1 until SPECTRUM) {
            var bit = SPECTRUM shr 1
            while (reversed and bit != 0) {
                reversed = reversed xor bit
                bit = bit shr 1
            }
            reversed = reversed or bit
            if (index < reversed) {
                realPart[index] = realPart[reversed].also { realPart[reversed] = realPart[index] }
            }
        }
        var length = 2
        while (length <= SPECTRUM) {
            val half = length / 2
            val angleStep = SPECTRUM / length
            for (block in 0 until SPECTRUM step length) {
                for (offset in 0 until half) {
                    val upper = block + offset
                    val lower = upper + half
                    val cosine = cosines[offset * angleStep]
                    val sine = sines[offset * angleStep]
                    val turnedReal = realPart[lower] * cosine - imaginaryPart[lower] * sine
                    val turnedImaginary = realPart[lower] * sine + imaginaryPart[lower] * cosine
                    realPart[lower] = realPart[upper] - turnedReal
                    imaginaryPart[lower] = imaginaryPart[upper] - turnedImaginary
                    realPart[upper] += turnedReal
                    imaginaryPart[upper] += turnedImaginary
                }
            }
            length *= 2
        }
    }

    private fun buildBands(): List<Pair<Int, DoubleArray>> {
        fun mel(frequency: Double) = 1127.0 * ln(1 + frequency / 700)
        val lowest = mel(20.0)
        val width = (mel(SAMPLE_RATE / 2.0) - lowest) / (BANDS + 1)
        return List(BANDS) { band ->
            val left = lowest + band * width
            val weights = DoubleArray(SPECTRUM / 2) { bin ->
                val position = (mel(bin * SAMPLE_RATE.toDouble() / SPECTRUM) - left) / width
                if (position <= 0 || position >= 2) 0.0 else if (position <= 1) position else 2 - position
            }
            val first = weights.indexOfFirst { it > 0 }
            val last = weights.indexOfLast { it > 0 }
            first to weights.copyOfRange(first, last + 1)
        }
    }

    companion object {
        const val SAMPLE_RATE = 16000
        const val BANDS = 80
        private const val FRAME = 400
        private const val HOP = 160
        private const val SPECTRUM = 512
    }
}
