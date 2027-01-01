package playground.hoerhilfe

import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Das Rauschfilter-Netz hält sehr leise Sprache für Geräusch, etwa einen Fernseher am anderen Ende des Zimmers.
 * Deshalb wird Leises vor dem Netz lauter gemacht und danach um genau denselben Faktor wieder leiser.
 * Bei lauten Stimmen geht die Verstärkung sofort zurück, damit nichts übersteuert.
 */
class QuietSpeechHelper(frameSize: Int, delaySamples: Int) {
    private var factor = HIGHEST
    // Das Netz gibt den Ton verzögert aus; bis dahin müssen die Faktoren aufgehoben werden.
    private val used = FloatArray(delaySamples + frameSize) { 1f }
    private var position = 0

    fun before(samples: ShortArray, enabled: Boolean) {
        val peak = max(1, samples.maxOf { abs(it.toInt()) })
        val target = if (!enabled) 1f else max(1f, min(min(HIGHEST, factor * RISE_PER_FRAME), LOUDEST_PEAK / peak))
        val start = factor
        for (index in samples.indices) {
            val ramped = start + (target - start) * min(1f, (index + 1f) / RAMP)
            // Ein plötzlicher Knall darf auch während des Übergangs nicht übersteuern.
            val now = if (enabled) max(1f, min(ramped, 32000f / max(1, abs(samples[index].toInt())))) else ramped
            samples[index] = Math.round(samples[index] * now).coerceIn(-32768, 32767).toShort()
            used[(position + index) % used.size] = now
        }
        factor = target
        position = (position + samples.size) % used.size
    }

    /** position zeigt jetzt auf den ältesten Faktor, also den, der zum ersten Wert der Ausgabe gehört. */
    fun after(samples: ShortArray) {
        for (index in samples.indices) {
            samples[index] = Math.round(samples[index] / used[(position + index) % used.size]).toShort()
        }
    }

    private companion object {
        /** 20 dB */
        const val HIGHEST = 10f
        const val LOUDEST_PEAK = 20000f
        /** Etwa 3 dB je Sekunde. */
        const val RISE_PER_FRAME = 1.0035f
        const val RAMP = 48
    }
}
