package playground.hoerhilfe

import android.content.Context
import android.os.Process
import android.util.Log
import java.util.concurrent.locks.LockSupport
import kotlin.concurrent.thread
import kotlin.math.PI
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.random.Random

/** Wie die App rechnet. Verzögerung durch Filter und Übergabe: 10, 20 und 40 ms. */
enum class Effort(val quickFilter: Boolean, val twoCores: Boolean) {
    /** Alles nacheinander; nur noch zum Vergleich in den Tests. */
    ONE_CORE(true, false),
    TWO_CORES(true, true),
    LIGHT_FILTER(false, true),
}

/** Was der Probelauf ergab. tooSlow: Auch mit dem leichten Rauschfilter bleibt für das Netz der eigenen Stimme zu wenig Zeit. */
class Fitting(val effort: Effort, val tooSlow: Boolean) {
    companion object {
        /** Im Betrieb kommen Klangregler und Erkennung dazu, zusammen 1 bis 2 ms je Häppchen von 10 ms; der Rest ist Luft. */
        private const val ROOM = 6.8f
        private const val HOPELESS = 9f

        /** Das Netz für die eigene Stimme geht vor: Reicht die Zeit nicht, wird der Rauschfilter leichter, nie das Netz weggelassen. */
        fun choose(measure: (quickFilter: Boolean) -> Float) =
            if (measure(true) <= ROOM) Fitting(Effort.TWO_CORES, false) else Fitting(Effort.LIGHT_FILTER, measure(false) > HOPELESS)
    }
}

/**
 * Lässt das Netz für die eigene Stimme und den Rauschfilter zusammen probelaufen, im echten Takt und auf zwei Kernen wie später im
 * Betrieb. Entschieden wird, bevor der Ton angeht, einmal je Version der App; danach schaltet nichts mehr um, denn das hörte man.
 */
class EffortMemory(private val context: Context) {
    private val stored = context.getSharedPreferences("aufwand", Context.MODE_PRIVATE)
    private val key = "probelauf_${BuildConfig.VERSION_CODE}_${BuildConfig.NETWORK}"

    /** wanted: false, wenn die App inzwischen ausgeschaltet wurde. */
    fun fitting(wanted: () -> Boolean = { true }): Fitting {
        stored.getString(key, null)?.let { return Fitting(Effort.valueOf(it), false) }
        val found = Fitting.choose { quickFilter ->
            measure(quickFilter, wanted).also { Log.i("Hoerhilfe", "Probelauf, schneller Rauschfilter $quickFilter: $it ms") }
        }
        // „Zu langsam“ wird nicht gemerkt, sondern beim nächsten Einschalten neu gemessen: Es könnte ein einmaliger Hänger gewesen sein.
        if (wanted() && !found.tooSlow) stored.edit().putString(key, found.effort.name).apply()
        return found
    }

    /** Millisekunden je Häppchen im Mittel. Auf einem eigenen Thread, damit die Bitte um schnelle Kerne nur für den Probelauf gilt. */
    private fun measure(quickFilter: Boolean, wanted: () -> Boolean): Float {
        var result = Float.POSITIVE_INFINITY
        thread(name = "Hörhilfe-Probelauf") {
            try {
                Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
                FastCores.use()
                val filter = NoiseFilter(context, quickFilter)
                try {
                    VoiceEraser.open(context, FloatArray(192) { 0.07f }, -30f).use { result = run(it, filter, wanted) }
                } finally {
                    filter.release()
                }
            } catch (problem: Exception) {
                Log.w("Hoerhilfe", "Probelauf ging nicht", problem)
            }
        }.join()
        return result
    }

    private fun run(net: VoiceEraser, filter: NoiseFilter, wanted: () -> Boolean): Float {
        val voice = TrialVoice(filter.quick)
        val forNet = ShortArray(filter.frameSize)
        val forFilter = ShortArray(filter.frameSize)
        val sums = LongArray(2)
        SecondCore({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            FastCores.use()
        }) { filter.process(forFilter, false) }.use { secondCore ->
            var due = System.nanoTime()
            for (round in 0 until WARM_UP + MEASURED) {
                if (!wanted()) return Float.POSITIVE_INFINITY
                voice.next(forNet)
                forNet.copyInto(forFilter)
                // Im echten Takt: In den Pausen dazwischen takten Handys herunter, am Stück gerechnet sähe es zu schnell aus.
                while (System.nanoTime() < due) LockSupport.parkNanos(due - System.nanoTime())
                val start = System.nanoTime()
                secondCore.begin()
                try {
                    net.process(forNet)
                } finally {
                    secondCore.await()
                }
                val end = System.nanoTime()
                if (round >= WARM_UP) sums[(round - WARM_UP) * 2 / MEASURED] += end - start
                due = max(due + FRAME, end)
            }
        }
        // Die bessere Hälfte zählt: Direkt nach dem Installieren hat das Handy oft nebenbei zu tun.
        return min(sums[0], sums[1]) / 1e6f / (MEASURED / 2)
    }

    private companion object {
        const val FRAME = 10_000_000L
        const val WARM_UP = 60
        const val MEASURED = 120
    }
}

/** Etwas, das der Rauschfilter für Sprache in einem Zimmer hält: Bei Stille und bloßem Rauschen spart er sich den größten Teil der Arbeit. */
class TrialVoice(quickFilter: Boolean) {
    /** So verrauscht, dass der jeweilige Rauschfilter etwa so lange rechnet wie an echter Sprache (ausprobiert, siehe TwoCoresTest). */
    private val noise = if (quickFilter) 250.0 else 2500.0
    private val random = Random(1)
    private var phase = 0.0
    private var position = 0

    fun next(frame: ShortArray) {
        for (index in frame.indices) {
            val time = position++ / 48000.0
            phase += 2 * PI * (140 + 35 * sin(2 * PI * 0.7 * time)) / 48000
            var tone = 0.0
            for (harmonic in 1..24) tone += sin(harmonic * phase) * (if (harmonic in 3..6 || harmonic in 12..16) 1.0 else 0.35) / harmonic
            val syllable = 0.25 + 0.75 * (0.5 + 0.5 * sin(2 * PI * 4 * time))
            frame[index] = (2500 * syllable * tone + random.nextDouble(-noise, noise)).toInt().toShort()
        }
    }
}
