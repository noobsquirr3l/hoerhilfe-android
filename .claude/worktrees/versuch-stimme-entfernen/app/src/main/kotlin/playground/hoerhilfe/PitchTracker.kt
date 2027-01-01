package playground.hoerhilfe

import kotlin.math.log2

/** Bestimmt die Stimmhöhe aus den letzten 32 ms (16 kHz). */
class PitchTracker {
    private val recent = FloatArray(LENGTH)

    /** Höhe in Oktaven (log2 von Hertz) oder NaN, wenn der Laut keine Stimmhöhe hat, etwa „s“. */
    fun track(newest: FloatArray): Float {
        recent.copyInto(recent, 0, newest.size)
        newest.copyInto(recent, LENGTH - newest.size)
        var bestLag = 0
        var bestLikeness = 0f
        // Erst jede zweite Verschiebung an jedem zweiten Wert, das spart drei Viertel der Rechnung.
        for (lag in SHORTEST_LAG..LONGEST_LAG step 2) {
            val likeness = likeness(lag, 2)
            // Kleiner Vorteil für kurze Verschiebungen, sonst gewinnt leicht die halbe Tonhöhe.
            if (likeness * (1.02f - lag * 0.0004f) > bestLikeness) {
                bestLikeness = likeness * (1.02f - lag * 0.0004f)
                bestLag = lag
            }
        }
        if (bestLag == 0) return Float.NaN
        val refined = (bestLag - 1..bestLag + 1).maxBy { likeness(it, 1) }
        return if (likeness(refined, 1) < CLEARLY_VOICED) Float.NaN else log2(SAMPLE_RATE / refined.toFloat())
    }

    private fun likeness(lag: Int, stride: Int): Float {
        var product = 0f
        var firstEnergy = 1e-9f
        var secondEnergy = 1e-9f
        for (index in LONGEST_LAG + 1 until LENGTH step stride) {
            val current = recent[index]
            val shifted = recent[index - lag]
            product += current * shifted
            firstEnergy += current * current
            secondEnergy += shifted * shifted
        }
        return product / kotlin.math.sqrt(firstEnergy * secondEnergy)
    }

    private companion object {
        const val SAMPLE_RATE = SpeakerFeatures.SAMPLE_RATE
        const val LENGTH = 512
        const val SHORTEST_LAG = 40   // 400 Hz
        const val LONGEST_LAG = 228   // 70 Hz
        const val CLEARLY_VOICED = 0.7f
    }
}
