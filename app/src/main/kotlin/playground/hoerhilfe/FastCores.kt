package playground.hoerhilfe

import android.util.Log
import java.io.File

/** Viele Handys haben schnelle und langsame Kerne. Für den Ton bittet die App um die schnellen, wenn es knapp wird. */
object FastCores {
    private val fast: IntArray by lazy {
        val speeds = (0 until Runtime.getRuntime().availableProcessors().coerceAtMost(64)).associateWith { core ->
            runCatching { File("/sys/devices/system/cpu/cpu$core/cpufreq/cpuinfo_max_freq").readText().trim().toInt() }.getOrDefault(0)
        }
        choose(speeds)
    }

    /** Alle Kerne außer der langsamsten Sorte; leer, wenn alle gleich sind oder es zu wenige wären. */
    fun choose(speeds: Map<Int, Int>): IntArray {
        val slowest = speeds.values.minOrNull() ?: return IntArray(0)
        if (slowest <= 0) return IntArray(0)
        return speeds.filterValues { it > slowest }.keys.sorted().toIntArray().takeIf { it.size >= 2 } ?: IntArray(0)
    }

    /** Für den aufrufenden Thread. false: Android entscheidet weiter allein. */
    fun use(): Boolean = try {
        fast.isNotEmpty() && prefer(fast)
    } catch (problem: Throwable) {
        Log.w("Hoerhilfe", "Schnelle Kerne gehen nicht", problem)
        false
    }

    private external fun prefer(cores: IntArray): Boolean

    init {
        runCatching { System.loadLibrary("hoerhilfe_ton") }
    }
}
