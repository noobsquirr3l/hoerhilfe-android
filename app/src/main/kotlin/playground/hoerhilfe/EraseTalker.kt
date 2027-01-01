package playground.hoerhilfe

import kotlin.math.abs
import kotlin.math.sign

/**
 * „Es spricht“, solange VoiceEraser läuft. Ein kleiner Regler führt eine Waage zwischen -1 (jemand anderes) und 1 (die eigene Stimme) nach:
 * Je deutlicher die Hinweise, desto schneller kippt sie. So springt die Anzeige bei klaren Stimmen sofort um und zappelt bei unklaren nicht.
 * Abgestimmt an 156 Gesprächen mit Handyklang.
 */
class EraseTalker {
    @Volatile var talker = Talker.NOBODY
        private set
    private var balance = 0f
    private var silence = SILENT

    /**
     * Je Häppchen von 10 ms. lead: Vorsprung der eigenen Stimme nach der Stimmerkennung, null, wenn die nicht mitläuft;
     * removedDecibel: was das Netz gerade wegnimmt.
     */
    fun judge(removedDecibel: Float, lead: Float?, speaking: Boolean) {
        if (!speaking) {
            // Nicht bei jedem Atemholen umspringen.
            if (++silence >= SILENT) {
                talker = Talker.NOBODY
                balance = 0f
            }
            return
        }
        silence = 0
        val network = ((removedDecibel - EVEN) / CLEAR).coerceIn(-1f, 1f)
        val hint = if (lead == null) network else
            (1 - RECOGNITION) * network + RECOGNITION * (lead / CLEAR_LEAD).coerceIn(-1f, 1f)
        balance += SPEED * abs(hint) * (sign(hint) - balance)
        if (balance > DECIDED) talker = Talker.SELF else if (balance < -DECIDED) talker = Talker.OTHER
    }

    companion object {
        /** Ab hier spricht das Netz eher für die eigene Stimme. */
        const val EVEN = 6f
        private const val CLEAR = 4f
        private const val CLEAR_LEAD = 3f
        /** Die Stimmerkennung weiß es besser als das Netz, das auch von ähnlichen Stimmen etwas wegnimmt. */
        private const val RECOGNITION = 0.8f
        private const val SPEED = 0.3f
        private const val DECIDED = 0.5f
        private const val SILENT = 60
    }
}
