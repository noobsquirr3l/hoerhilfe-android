package playground.hoerhilfe

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Regelt vier Frequenzbereiche getrennt, wie es Hörgeräte tun: Leise Konsonanten werden angehoben,
 * auch wenn gleichzeitig ein lauter Vokal klingt.
 */
internal class MultibandCompressor(sampleRate: Int) {
    private val middleSplit = Crossover(sampleRate, 1500.0)
    private val lowSplit = Crossover(sampleRate, 500.0)
    private val highSplit = Crossover(sampleRate, 4000.0)
    // Gleichen die Laufzeit der jeweils anderen Weiche aus, sonst entstehen Löcher im Klang.
    private val lowAlignment = Crossover(sampleRate, 4000.0)
    private val highAlignment = Crossover(sampleRate, 500.0)

    // Bei diesem Pegel bleibt ein Bereich unverändert, Leiseres wird angehoben. An echter Sprache abgestimmt.
    private val bands = listOf(-32.0, -32.0, -28.0, -28.0).map { BandLeveler(sampleRate, it) }

    fun next(input: Double): Double {
        middleSplit.split(input)
        val upperHalf = middleSplit.high
        lowAlignment.split(middleSplit.low)
        lowSplit.split(lowAlignment.low + lowAlignment.high)
        highAlignment.split(upperHalf)
        highSplit.split(highAlignment.low + highAlignment.high)
        return bands[0].next(lowSplit.low) + bands[1].next(lowSplit.high) +
            bands[2].next(highSplit.low) + bands[3].next(highSplit.high)
    }
}

/** Frequenzweiche (Linkwitz-Riley, 24 dB je Oktave): low + high klingt wieder wie das Original. */
internal class Crossover(sampleRate: Int, frequency: Double) {
    private val lowFilters = List(2) { Biquad().apply { setLowPass(sampleRate, frequency) } }
    private val highFilters = List(2) { Biquad().apply { setHighPass(sampleRate, frequency) } }
    var low = 0.0
        private set
    var high = 0.0
        private set

    fun split(input: Double) {
        low = lowFilters[1].next(lowFilters[0].next(input))
        high = highFilters[1].next(highFilters[0].next(input))
    }
}

private class BandLeveler(sampleRate: Int, neutralDecibel: Double) {
    private val neutral = VoiceBooster.decibelToFactor(neutralDecibel)
    private val quietest = VoiceBooster.decibelToFactor(neutralDecibel - 25)
    private val attackStep = 1 - exp(-1 / (0.005 * sampleRate))
    private val releaseStep = 1 - exp(-1 / (0.08 * sampleRate))
    private var loudness = 0.0

    fun next(input: Double): Double {
        val level = abs(input)
        loudness += (if (level > loudness) attackStep else releaseStep) * (level - loudness) + 1e-20
        val gain = min(MAXIMUM_BOOST, (max(loudness, 1e-9) / neutral).pow(1 / RATIO - 1))
        // Fast Stille ist Restrauschen, keine Sprache: dort die Anhebung wieder zurücknehmen.
        val speechShare = min(1.0, loudness / quietest)
        return input * (if (gain > 1) 1 + (gain - 1) * speechShare else gain)
    }

    private companion object {
        const val RATIO = 2.5
        val MAXIMUM_BOOST = VoiceBooster.decibelToFactor(12.0)
    }
}
