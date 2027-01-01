package playground.hoerhilfe

import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/**
 * Die angezeigte Zahl „so viel dB leiser“. Ein kleiner Regler führt sie nach: Je weiter sie danebenliegt, desto schneller.
 * So springt sie in einer Zehntelsekunde mit und zappelt trotzdem nicht. Ist es still, gibt es nichts zu messen; dann bleibt sie stehen.
 */
class ShownDecibel {
    @Volatile var decibel = 0f
        private set
    private var before = 0f
    private var after = 0f

    /** Je Häppchen von 10 ms die Energie vor und nach dem Entfernen. */
    fun follow(energyBefore: Float, energyAfter: Float) {
        before += SMOOTHING * (energyBefore - before)
        after += SMOOTHING * (energyAfter - after)
        if (before < VoiceEraser.QUIETEST || energyBefore < VoiceEraser.QUIETEST) return
        val apart = max(0f, 10 * log10(before / max(after, 1e-12f))) - decibel
        decibel += apart * (abs(apart) / FAR).coerceIn(CALM, FAST)
    }

    private companion object {
        const val SMOOTHING = 0.2f
        /** Ab so viel dB daneben geht es mit voller Geschwindigkeit. */
        const val FAR = 10f
        const val CALM = 0.05f
        const val FAST = 0.5f
    }
}
