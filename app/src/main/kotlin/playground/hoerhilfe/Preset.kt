package playground.hoerhilfe

/** Fertige Einstellungen zum Auswählen. „Leise Laute anheben“ und „Stille leiser“ bleiben, wie sie sind. */
enum class Preset(
    val title: Int,
    private val dimDecibel: Float,
    private val suppressionDecibel: Float,
    private val gainDecibel: Float,
    private val clarityDecibel: Float,
    private val warmthDecibel: Float = 6f,
) {
    CONVERSATION(R.string.preset_conversation, dimDecibel = 30f, suppressionDecibel = 40f, gainDecibel = 24f, clarityDecibel = 8f,
        warmthDecibel = 12f),
    /** Umgebung nur wenig dämpfen, sonst verschwinden Musik und Geräusche aus dem Film. */
    TELEVISION(R.string.preset_television, dimDecibel = 15f, suppressionDecibel = 20f, gainDecibel = 18f, clarityDecibel = 12f);

    fun apply() {
        Settings.filterEnabled = true
        Settings.dimOwnVoice = true
        Settings.dimDecibel = dimDecibel
        Settings.suppressionDecibel = suppressionDecibel
        Settings.gainDecibel = gainDecibel
        Settings.clarityDecibel = clarityDecibel
        Settings.warmthDecibel = warmthDecibel
    }

    private fun matches() = Settings.filterEnabled && Settings.dimOwnVoice && Settings.dimDecibel == dimDecibel &&
        Settings.suppressionDecibel == suppressionDecibel && Settings.gainDecibel == gainDecibel &&
        Settings.clarityDecibel == clarityDecibel && Settings.warmthDecibel == warmthDecibel

    companion object {
        /** null = eigene Einstellungen. */
        fun current() = entries.find { it.matches() }

        /** Wer bis 0.22 „Gespräch“ gewählt hatte, bekommt die neuen Werte statt „Eigene Einstellungen“. */
        fun renewConversation() {
            if (Settings.suppressionDecibel != 60f || Settings.warmthDecibel != 6f) return
            Settings.suppressionDecibel = CONVERSATION.suppressionDecibel
            Settings.warmthDecibel = CONVERSATION.warmthDecibel
            if (current() == CONVERSATION) return
            Settings.suppressionDecibel = 60f
            Settings.warmthDecibel = 6f
        }
    }
}
