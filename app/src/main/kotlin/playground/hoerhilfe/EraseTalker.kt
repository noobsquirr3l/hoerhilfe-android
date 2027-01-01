package playground.hoerhilfe

/**
 * Wer spricht, solange VoiceEraser die eigene Stimme herausrechnet. Nur für die Anzeige.
 * Nimmt das Netz viel weg, war es die eigene Stimme; bleibt danach noch Sprache übrig, spricht jemand anderes.
 */
class EraseTalker {
    @Volatile var talker = Talker.NOBODY
        private set
    private var candidate = Talker.NOBODY
    private var frames = 0

    /** Je Häppchen von 10 ms. */
    fun judge(removedDecibel: Float, speechLeft: Boolean) {
        val now = when {
            removedDecibel >= CLEARLY_OWN -> Talker.SELF
            speechLeft -> Talker.OTHER
            else -> Talker.NOBODY
        }
        if (now != candidate) {
            candidate = now
            frames = 0
        }
        // Nicht bei jedem Atemholen umspringen; die eigene Stimme zeigt es schneller an als alles andere.
        if (++frames >= if (now == Talker.SELF) SOON else CALMLY) talker = now
    }

    private companion object {
        const val CLEARLY_OWN = 6f
        const val SOON = 8
        const val CALMLY = 35
    }
}
