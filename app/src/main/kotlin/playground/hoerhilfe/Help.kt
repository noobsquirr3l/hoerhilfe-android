package playground.hoerhilfe

import android.content.Context
import android.graphics.Typeface
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.StyleSpan

/** Die Anleitung hinter dem Knopf „Hilfe“. */
object Help {
    private val sections = listOf(
        R.string.help_table_title to R.string.help_table,
        R.string.help_safety_title to R.string.help_safety,
        R.string.help_place_title to R.string.help_place,
        R.string.help_start_title to R.string.help_start,
        R.string.help_learn_title to R.string.help_learn,
        R.string.help_again_title to R.string.help_again,
        R.string.help_trouble_title to R.string.help_trouble,
        R.string.help_good_title to R.string.help_good,
    )

    fun text(context: Context): CharSequence {
        val text = SpannableStringBuilder()
        for ((heading, content) in sections) {
            if (text.isNotEmpty()) text.append("\n\n")
            val start = text.length
            text.append(context.getString(heading))
            text.setSpan(StyleSpan(Typeface.BOLD), start, text.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            text.append("\n" + context.getString(content))
        }
        return text
    }
}
