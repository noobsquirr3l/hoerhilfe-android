package playground.hoerhilfe

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/**
 * Zähmt scharfe S-Laute. „Stimme deutlicher“ und „Leise Laute anheben“ heben beide die Höhen, ein „ss“ also doppelt.
 * Kommt deshalb nach beiden und senkt nur die Höhen, und nur so lange, wie sie verglichen mit der Stimme zu laut sind.
 *
 * An 18 Stimmen: „ss“ gegen Vokale im Original -12 dB, durch die beiden Anhebungen -1, hiermit rund -7. Andere hohe Laute verlieren 2 dB.
 */
class DeEsser(sampleRate: Int) {
    /** Um etwa so viel dB wird ein scharfes „ss“ leiser; 0 = aus. */
    @Volatile var softerDecibel = 6f
    private var applied = Float.NaN
    private var allowed = 1.0
    private var most = 1.0
    private val split = Crossover(sampleRate, FREQUENCY)
    private val attack = 1 - exp(-1 / (0.001 * sampleRate))
    private val release = 1 - exp(-1 / (0.03 * sampleRate))
    private val learn = 1 - exp(-1 / (0.2 * sampleRate))
    private val forget = 1 - exp(-1 / (1.5 * sampleRate))
    private var sharp = 0.0
    /** Wie laut die Stimme unterhalb der S-Laute zuletzt war; klingt langsam ab, damit ein „ss“ am Satzende noch einen Vergleich hat. */
    private var voice = 0.0

    fun process(samples: ShortArray) {
        val softer = softerDecibel
        if (softer != applied) {
            // Bei 6 dB: ab 9 dB unter der Stimme, höchstens 15 dB weniger. So abgestimmt und auf dem Handy für gut befunden.
            allowed = VoiceBooster.decibelToFactor(3.0 - 2 * softer)
            most = VoiceBooster.decibelToFactor(-2.5 * softer)
            applied = softer
        }
        for (index in samples.indices) {
            split.split(samples[index] / VoiceBooster.FULL_SCALE)
            val low = abs(split.low)
            val high = abs(split.high)
            voice += (if (low > voice) learn else forget) * (low - voice) + 1e-20
            sharp += (if (high > sharp) attack else release) * (high - sharp) + 1e-20
            val limit = max(voice * allowed, QUIETEST)
            val factor = if (sharp <= limit) 1.0 else max(most, (sharp / limit).pow(1 / RATIO - 1))
            // Beim Zusammensetzen verschiebt die Weiche Wellen gegeneinander, einzelne Spitzen könnten sonst über die Grenze geraten.
            val sum = split.low + split.high * factor
            samples[index] = (sum.coerceIn(-VoiceBooster.CEILING, VoiceBooster.CEILING) * VoiceBooster.FULL_SCALE).toInt().toShort()
        }
    }

    companion object {
        private const val FREQUENCY = 4500.0
        private const val RATIO = 10.0
        /** Leiser als das stört kein „ss“, und Restrauschen bleibt, wie es ist. */
        private val QUIETEST = VoiceBooster.decibelToFactor(-45.0)
    }
}
