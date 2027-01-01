package playground.hoerhilfe

/**
 * Die empfohlenen Einstellungen, zugleich die nach dem Installieren. Damit war die eigene Stimme auf dem Handy ganz weg, auch bei laufendem
 * Fernseher, und die anderen blieben: Das Netz macht die Arbeit. „Eigene Stimme leiser“ ist aus, denn auf langsamen Handys schafft die
 * Stimmerkennung nicht beides zugleich, und dann versagen beide. Der Tonweg bleibt, wie er ist.
 */
object Recommended {
    fun apply() {
        Settings.filterEnabled = true
        Settings.suppressionDecibel = 30f
        Settings.gainDecibel = 12f
        Settings.clarityDecibel = 8f
        Settings.softerSDecibel = 6f
        Settings.warmthDecibel = 6f
        Settings.multibandEnabled = true
        Settings.silenceReduced = true
        Settings.quietSpeech = true
        Settings.dimOwnVoice = false
        Settings.dimDecibel = 10f
        Settings.eraseOwnVoice = true
        Settings.eraseDecibel = 30f
    }

    /**
     * Wer bis 0.26 eine der Voreinstellungen unverändert benutzte, bekommt die neuen Werte. Nur „Stimme lauter“ bleibt, damit es für niemanden von
     * selbst lauter oder leiser wird, und wer das Entfernen ausgeschaltet hatte, behält auch das.
     */
    fun renewOldPresets() {
        val now = listOf(Settings.dimDecibel, Settings.suppressionDecibel, Settings.gainDecibel, Settings.clarityDecibel, Settings.warmthDecibel)
        if (!Settings.filterEnabled || !Settings.dimOwnVoice || now !in OLD_CONVERSATIONS && now != OLD_GROUP) return
        val gain = Settings.gainDecibel
        val erase = Settings.eraseOwnVoice || now == OLD_GROUP // dort war es immer aus
        apply()
        Settings.gainDecibel = gain
        Settings.eraseOwnVoice = erase
    }

    /** Bis 0.29 lief ab Werk beides. Wer daran nichts geändert hat, bekommt auch hier die neue Voreinstellung. */
    fun leaveItToTheNet() {
        if (Settings.eraseOwnVoice && Settings.eraseDecibel == 30f && Settings.dimDecibel == 10f) Settings.dimOwnVoice = false
    }

    // Eigene Stimme leiser, Umgebung, lauter, deutlicher, wärmer
    private val OLD_CONVERSATIONS = listOf(listOf(30f, 60f, 24f, 8f, 6f), listOf(30f, 40f, 24f, 8f, 12f)) // bis 0.22, ab 0.23
    private val OLD_GROUP = listOf(15f, 20f, 18f, 12f, 6f)
}
