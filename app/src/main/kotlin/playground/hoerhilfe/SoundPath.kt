package playground.hoerhilfe

import android.media.AudioDeviceInfo

/** Ein Weg vom Mikrofon zum Kopfhörer. Der Ton-Thread liest, rechnet und schreibt Häppchen von 10 ms. */
interface SoundPath : AutoCloseable {
    /** Für die Anzeige in der App. */
    val description: String
    /** So oft lief der Kopfhörer leer. */
    val underruns: Int
    /** Vom Mikrofon bis zum Kopfhörer, ohne Rauschfilter; null = nicht messbar. */
    val delayMilliseconds: Int?

    /** Liest ab offset höchstens size Werte und liefert, wie viele es wurden. */
    fun read(samples: ShortArray, offset: Int, size: Int): Int
    fun write(samples: ShortArray)
    /** Nach einem Aussetzer: etwas mehr Vorrat, dafür etwas mehr Verzögerung. */
    fun growBuffer()
    /** Einmal je Sekunde fragen: So viele Häppchen sollen weg, weil sich nach einem Hänger Ton angestaut hat. */
    fun framesToSkip(): Int
}

class DirectSoundLost : Exception("das Mikrofon liefert nichts mehr")

/** Der direkte Weg über Oboe (Google, Apache 2.0): kleinere Puffer, wenn das Handy es erlaubt, am Mischer vorbei. */
class DirectSoundPath(
    private val sampleRate: Int, private val frameSize: Int,
    microphone: AudioDeviceInfo?, headphones: AudioDeviceInfo?, performanceSource: Boolean,
) : SoundPath {
    private var handle = open(sampleRate, frameSize, microphone?.id ?: 0, headphones?.id ?: 0, performanceSource)
    private val backlog = BacklogCounter(frameSize)
    override val description = "Oboe (${describe(handle)})"
    override val underruns get() = underruns(handle)
    override val delayMilliseconds get() = delay(handle).takeIf { it >= 0 }

    override fun read(samples: ShortArray, offset: Int, size: Int): Int {
        val count = read(handle, samples, offset, size)
        if (count <= 0) throw DirectSoundLost()
        return count
    }

    override fun write(samples: ShortArray) {
        // Was vor dem neuen Häppchen noch da ist, ist der Spielraum für langsames Rechnen.
        backlog.observe(waiting(handle))
        write(handle, samples, samples.size)
    }

    /** Der Vorrat wächst bei einem Aussetzer von selbst; hier wird nur gemerkt, dass er gebraucht wird. */
    override fun growBuffer() = backlog.underrunHappened()

    override fun framesToSkip() = backlog.framesToSkip()

    override fun close() {
        if (handle != 0L) close(handle)
        handle = 0
    }

    private external fun open(sampleRate: Int, frameSize: Int, microphoneId: Int, headphonesId: Int, performanceSource: Boolean): Long
    private external fun close(handle: Long)
    private external fun read(handle: Long, samples: ShortArray, offset: Int, size: Int): Int
    private external fun write(handle: Long, samples: ShortArray, size: Int)
    private external fun underruns(handle: Long): Int
    private external fun waiting(handle: Long): Int
    private external fun delay(handle: Long): Int
    private external fun describe(handle: Long): String

    private companion object {
        init {
            System.loadLibrary("hoerhilfe_ton")
        }
    }
}

/**
 * Zählt, wie viel Ton zwischen Mikrofon und Kopfhörer wartet. Nur was eine ganze Sekunde lang nie abgebaut
 * wurde, ist echter Rückstand. Gezählt wird der wirkliche Inhalt, nicht geschätzt aus Zeitstempeln wie in 0.5.
 * Folgt auf das Aufholen gleich ein Aussetzer, war der Vorrat nötig: Dann bleibt künftig mehr stehen, sonst würden sich
 * Weglassen und Aussetzer endlos abwechseln.
 */
class BacklogCounter(private val frameSize: Int) {
    private var lowest = Int.MAX_VALUE
    private var allowed = 1
    private var secondsSinceSkip = NEEDED_WITHIN

    fun observe(waiting: Int) {
        lowest = minOf(lowest, waiting)
    }

    fun framesToSkip(): Int {
        val frames = if (lowest == Int.MAX_VALUE) 0 else lowest / frameSize
        lowest = Int.MAX_VALUE
        if (frames <= allowed) {
            secondsSinceSkip++
            return 0
        }
        secondsSinceSkip = 0
        return frames - allowed
    }

    fun underrunHappened() {
        if (secondsSinceSkip >= NEEDED_WITHIN) return
        allowed = minOf(allowed + 1, MOST_ALLOWED)
        secondsSinceSkip = NEEDED_WITHIN
    }

    private companion object {
        /** Sekunden, in denen ein Aussetzer noch als Folge des Aufholens gilt. */
        const val NEEDED_WITHIN = 5
        const val MOST_ALLOWED = 8
    }
}
