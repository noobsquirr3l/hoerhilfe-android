package playground.hoerhilfe

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.log2
import kotlin.math.max
import kotlin.math.sqrt

/**
 * Der Bordcomputer von VoiceEraser, wie bordcomputer.py: sagt dem Netz zweimal je Sekunde, wie sehr die letzte Sekunde nach dem Träger
 * und nach dem zuletzt gehörten anderen klingt und wie laut und hoch sie ist, verglichen mit dem Träger sonst. Alles bleibt im Arbeitsspeicher.
 *
 * Mit guest wie nachbar.py: dazu der Stimmabdruck des anderen selbst, die Klangfarben beider und wann beide zuletzt sicher zu hören waren.
 *
 * push und current kommen vom Ton-Thread, work von einem zweiten.
 */
class VoiceBoard(private val fingerprint: FloatArray, scale: FloatArray, private val guest: Boolean = false) {
    private class Second(val samples: FloatArray, val loudness: FloatArray, val frame: Long)
    private class Report(val values: FloatArray, val from: Long)

    private val size = fingerprint.size
    private val middle = scale.copyOfRange(0, size)
    private val spread = scale.copyOfRange(size, size + size * size)
    private val top = scale.last()

    private val recent = FloatArray(SECOND)
    private var frames = 0L
    @Volatile private var waiting: Second? = null
    @Volatile private var next: Report? = null
    private var values = FloatArray(if (guest) VALUES + GUEST else VALUES)
    /** Lautstärke je Tonhöhe in der letzten Sekunde; die Reihenfolge der Häppchen ist egal. */
    private val loud = FloatArray(if (guest) FRAMES * BINS else 0)

    // Merkt sich nur der zweite Thread. Hinten steht jeweils das Gewicht.
    private val other = FloatArray(size + 1)
    private val level = FloatArray(2)
    private val tone = FloatArray(2)
    /** Klangfarbe von Träger und anderem. */
    private val colours = List(2) { FloatArray(BINS + 1) }
    private val lastSure = LongArray(2)

    /** Die nächsten 10 ms bei 16 kHz. */
    fun push(newest: FloatArray, loudness: FloatArray? = null) {
        recent.copyInto(recent, 0, newest.size)
        newest.copyInto(recent, SECOND - newest.size)
        loudness?.copyInto(loud, (frames % FRAMES).toInt() * BINS)
        frames++
        if (frames % EVERY == 0L && frames * newest.size > SECOND) waiting = Second(recent.copyOf(), loud.copyOf(), frames)
    }

    /** Was das Netz beim nächsten Häppchen wissen darf: Im Training kam jeder Bericht 100 ms später. */
    fun current(): FloatArray {
        next?.let { if (frames >= it.from) { values = it.values; next = null } }
        return values
    }

    /** Rechnet einen wartenden Bericht aus. false: Es gab nichts zu tun. */
    fun work(recognizer: VoiceRecognizer): Boolean {
        val second = waiting ?: return false
        waiting = null
        next = Report(judge(second, recognizer), second.frame + LATE)
        return true
    }

    private fun judge(second: Second, recognizer: VoiceRecognizer): FloatArray {
        val samples = second.samples
        var power = 0.0
        for (sample in samples) power += sample.toDouble() * sample
        power /= samples.size
        val heard = sqrt(power) > QUIET
        val loud = 5 * log10(max(power, 1e-9)).toFloat()
        val now = recognizer.fingerprint(samples)
        val (height, share) = pitch(samples)
        val clear = heard && share > VOICED
        val own = likeness(now, fingerprint)
        val report = FloatArray(if (guest) VALUES + GUEST else VALUES)
        fun note(place: Int, there: Boolean, value: () -> Float) {
            if (there) { report[place] = 1f; report[place + 1] = value() }
        }
        note(0, heard) { own }
        note(2, heard && other[size] > 0) { likeness(now, VoiceRecognizer.normalize(other.copyOf(size))) }
        note(4, heard && level[1] > 0) { (loud - level[0] / level[1]).coerceIn(-1f, 1f) }
        note(6, clear && tone[1] > 0) { (height - tone[0] / tone[1]).coerceIn(-1f, 1f) }
        // Erst danach dazulernen, sonst vergliche sich das Fenster mit sich selbst.
        if (clear && own < SURE_OTHER) {
            for (index in 0 until size) other[index] = FADE * other[index] + now[index]
            other[size] = FADE * other[size] + 1
        }
        if (clear && own > SURE_OWN) {
            level[0] = FADE * level[0] + loud; level[1] = FADE * level[1] + 1
            tone[0] = FADE * tone[0] + height; tone[1] = FADE * tone[1] + 1
        }
        if (guest) {
            if (clear && own > SURE_OWN) meet(0, second)
            if (clear && own < SURE_OTHER) meet(1, second)
            var place = VALUES
            if (other[size] > 0) {
                report[place] = 1f
                VoiceRecognizer.normalize(other.copyOf(size)).copyInto(report, place + 1)
            }
            place += 1 + size
            for (colour in colours) {
                if (colour[BINS] > 0) {
                    report[place] = 1f
                    for (bin in 0 until BINS) report[place + 1 + bin] = colour[bin] / colour[BINS]
                }
                place += 1 + BINS
            }
            for (person in 0..1) report[place + person] = lastSure[person].toFloat()
        }
        return report
    }

    /** Lernt die Klangfarbe dessen, der in dieser Sekunde sicher zu hören war. Pausen zählen nicht. */
    private fun meet(person: Int, second: Second) {
        lastSure[person] = second.frame
        val means = FloatArray(FRAMES) { frame -> (0 until BINS).fold(0f) { sum, bin -> sum + second.loudness[frame * BINS + bin] } / BINS }
        val limit = means.max() - PAUSE
        val strong = means.indices.filter { means[it] > limit }
        val average = FloatArray(BINS) { bin -> strong.fold(0f) { sum, frame -> sum + second.loudness[frame * BINS + bin] } / strong.size }
        val whole = average.average().toFloat()
        val colour = colours[person]
        for (bin in 0 until BINS) colour[bin] = FADE * colour[bin] + (average[bin] - whole) / 5
        colour[BINS] = FADE * colour[BINS] + 1
    }

    private fun likeness(found: FloatArray, unit: FloatArray): Float {
        var alike = 0f
        var usual = 0f
        var scatter = 0f
        for (row in 0 until size) {
            alike += found[row] * unit[row]
            usual += middle[row] * unit[row]
            var sum = 0f
            for (column in 0 until size) sum += unit[column] * spread[column * size + row]
            scatter += sum * unit[row]
        }
        return ((alike - usual) / sqrt(max(scatter, 1e-8f)) / top).coerceIn(0f, 1f)
    }

    /** Mittlere Tonhöhe in Oktaven über 150 Hz und der Anteil der Stücke, die eine haben. */
    private fun pitch(samples: FloatArray): Pair<Float, Float> {
        val count = 1 + (samples.size - PIECE) / STEP
        val energies = FloatArray(count)
        val heights = FloatArray(count)
        val lags = IntArray(count)
        val piece = FloatArray(PIECE)
        for (number in 0 until count) {
            var mean = 0f
            for (index in 0 until PIECE) mean += samples[number * STEP + index]
            mean /= PIECE
            for (index in 0 until PIECE) piece[index] = (samples[number * STEP + index] - mean) * WINDOW[index]
            energies[number] = alike(piece, 0)
            var best = Float.NEGATIVE_INFINITY
            for (lag in SHORTEST..LONGEST) alike(piece, lag).let { if (it > best) { best = it; lags[number] = lag } }
            heights[number] = best / max(energies[number], 1e-9f)
        }
        val loudest = energies.max()
        val voiced = (0 until count).filter { heights[it] > 0.45f && energies[it] > 0.05f * loudest && lags[it] > SHORTEST }
        if (voiced.isEmpty()) return 0f to 0f
        val octaves = voiced.map { log2(16000f / lags[it] / 150f) }.sorted()
        return octaves[(octaves.size - 1) / 2] to voiced.size.toFloat() / count
    }

    private fun alike(piece: FloatArray, lag: Int): Float {
        var sum = 0f
        for (index in lag until PIECE) sum += piece[index] * piece[index - lag]
        return sum
    }

    companion object {
        const val VALUES = 8
        /** Tonhöhen von 0 bis 8 kHz. */
        const val BINS = 161
        /** Abdruck des anderen, zwei Klangfarben, jeweils mit Merker, und zwei Zeitpunkte. */
        const val GUEST = 1 + 192 + 2 * (1 + BINS) + 2
        private const val FRAMES = 100
        private const val PAUSE = 4.6f  // 20 dB unter dem Lautesten
        /** 10 ms bei 16 kHz. */
        const val HOP = 160
        private const val SECOND = 16000
        private const val EVERY = 50
        private const val LATE = 10
        private const val QUIET = 5e-4
        private const val SURE_OWN = 0.6f
        private const val SURE_OTHER = 0.3f
        private const val FADE = 0.9f
        private const val VOICED = 0.3f
        private const val PIECE = 640
        private const val STEP = 320
        private const val SHORTEST = 40  // 400 Hz
        private const val LONGEST = 228  // 70 Hz
        private val WINDOW = FloatArray(PIECE) { (0.5 - 0.5 * cos(2 * PI * it / PIECE)).toFloat() }
    }
}
