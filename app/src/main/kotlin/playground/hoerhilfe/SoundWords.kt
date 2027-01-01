package playground.hoerhilfe

import android.content.Context

/** Meldungen aus dem Tonteil (auch aus direct_sound.cpp) sind im Code deutsch; für die Anzeige werden sie hier übersetzt. */
object SoundWords {
    // Ganze Sätze vor einzelnen Wörtern, sonst bliebe vom Satz nur ein halber übersetzt.
    private val words = listOf(
        "Mikrofon ist nicht verfügbar" to R.string.microphone_unavailable,
        "das Mikrofon liefert nichts mehr" to R.string.microphone_silent,
        "Mikrofon liefert nichts" to R.string.microphone_silent,
        "Das Netz ließ sich nicht laden" to R.string.filter_not_loaded,
        "Oboe ist ausgefallen" to R.string.oboe_lost,
        "Oboe geht nicht" to R.string.oboe_fails,
        "Oboe fehlt in dieser App" to R.string.oboe_missing,
        "bisheriger" to R.string.path_classic,
        "exklusiv" to R.string.path_exclusive,
        "geteilt" to R.string.path_shared,
        "schnell" to R.string.path_fast,
        "langsam" to R.string.path_slow,
        "Mikrofon" to R.string.path_microphone,
        "Kopfhörer" to R.string.path_headphones,
    )
    private val pattern = Regex(words.joinToString("|") { Regex.escape(it.first) })
    private val translations = words.toMap()

    fun translate(context: Context, text: String) =
        pattern.replace(text) { context.getString(translations.getValue(it.value)) }
}
