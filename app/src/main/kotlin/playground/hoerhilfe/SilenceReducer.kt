package playground.hoerhilfe

import kotlin.math.max
import kotlin.math.min
import kotlin.math.sqrt

/**
 * Nimmt die Verstärkung zurück, wenn nur Grundrauschen da ist, sonst wird Stille zu lautem Rauschen.
 * Wie laut das Rauschen ist, lernt er laufend aus den leisesten Momenten der letzten Sekunden.
 * Rechnet in Stücken von 1 ms und braucht keine zusätzliche Verzögerung.
 */
class SilenceReducer(sampleRate: Int) {
    private val stepSize = sampleRate / 1000
    private var level = SILENT
    private var smoothLevel = SILENT
    private val recentMinimums = DoubleArray(4) { LOWEST_FLOOR }
    private var currentMinimum = 0.0
    private var stepsInWindow = 0
    private var holdSteps = 0
    private var reduction = 0.0
    private var factor = 1.0

    /** Schreibt für jeden Wert in samples (vor der Verstärkung) den Faktor nach factors. */
    fun measure(samples: DoubleArray, factors: DoubleArray, enabled: Boolean) {
        var start = 0
        while (start < samples.size) {
            val end = min(start + stepSize, samples.size)
            var energy = 0.0
            for (index in start until end) energy += samples[index] * samples[index]
            val target = if (enabled) VoiceBooster.decibelToFactor(-nextReduction(sqrt(energy / (end - start)))) else 1.0
            val previous = factor
            for (index in start until end) factors[index] = previous + (target - previous) * (index - start + 1) / (end - start)
            factor = target
            start = end
        }
    }

    private fun nextReduction(stepLevel: Double): Double {
        val now = max(SILENT, VoiceBooster.factorToDecibel(stepLevel))
        level += (if (now > level) 0.5 else 0.05) * (now - level)
        smoothLevel += 0.03 * (now - smoothLevel)
        currentMinimum = min(currentMinimum, smoothLevel)
        if (++stepsInWindow == WINDOW_STEPS) {
            recentMinimums.copyInto(recentMinimums, 0, 1)
            recentMinimums[recentMinimums.size - 1] = currentMinimum
            currentMinimum = 0.0
            stepsInWindow = 0
        }
        val floor = recentMinimums.min().coerceIn(LOWEST_FLOOR, HIGHEST_FLOOR)
        val missing = floor + MARGIN - level
        if (missing <= 0) holdSteps = HOLD_STEPS else if (holdSteps > 0) holdSteps--
        val wanted = if (holdSteps > 0) 0.0 else min(MAXIMUM_REDUCTION, missing * STEEPNESS)
        // Schnell auf, damit kein Wortanfang fehlt, langsam zu, damit es nicht pumpt.
        reduction += (if (wanted < reduction) 0.5 else 0.01) * (wanted - reduction)
        return reduction
    }

    private companion object {
        const val SILENT = -100.0
        const val LOWEST_FLOOR = -85.0
        /** Lauter gilt nicht als Grundrauschen, sonst würde in lauter Umgebung leise Sprache mit gedämpft. */
        const val HIGHEST_FLOOR = -58.0
        const val MARGIN = 9.0
        const val STEEPNESS = 3.0
        const val MAXIMUM_REDUCTION = 30.0
        const val WINDOW_STEPS = 1000
        const val HOLD_STEPS = 200
    }
}
