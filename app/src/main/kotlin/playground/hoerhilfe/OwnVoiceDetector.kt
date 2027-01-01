package playground.hoerhilfe

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Was die App sich von der eigenen Stimme merkt: Stimmabdruck, übliche Lautstärke und Höhe, keine Aufnahme.
 * pitch in Oktaven (log2 von Hertz); NaN bei Profilen aus Version 0.2, dann lernt der Detector sie nebenbei.
 * typicalSimilarity: wie ähnlich kurze Stücke dieser Stimme ihrem Abdruck sind. Das ist von Mensch zu Mensch verschieden.
 */
class VoiceProfile(
    val fingerprint: FloatArray,
    val levelDecibel: Float,
    val pitch: Float = Float.NaN,
    val typicalSimilarity: Float = 0.5f,
    /** Abdruck aus Stücken von 3 Sekunden, wie im Training von VoiceEraser; null bei Profilen von vor 0.17. */
    val longFingerprint: FloatArray? = null,
    /** So viel dB nahm VoiceEraser beim Prüfen nach dem Lernen weg; NaN, wenn nie geprüft. */
    val erasedDecibel: Float = Float.NaN,
) {
    /** Sonst ist „Eigene Stimme leiser“ die bessere Wahl. */
    val erasable get() = longFingerprint != null && (erasedDecibel.isNaN() || erasedDecibel >= VoiceEraser.WORKS_WELL)
}

enum class Talker { NOBODY, UNSURE, SELF, OTHER }

/**
 * Entscheidet laufend, ob gerade die eigene Stimme zu hören ist. Zwei Hinweise:
 * Lautstärke und Stimmhöhe (nach etwa 50 ms, aber nur eine Vermutung) und der Stimmabdruck (sicherer, braucht 0,3 s).
 *
 * Nach jeder kleinen Pause gilt wieder UNSURE, also fast volle Lautstärke (siehe justSpoke). So geht ein kurzes „ja“
 * des Gegenübers nicht unter; dafür ist die eigene Stimme nach einer Pause manchmal kurz etwas lauter.
 *
 * push kommt vom Ton-Thread; nextWindow und judge von einem zweiten Thread, der das Netz rechnet.
 */
class OwnVoiceDetector(private val profile: VoiceProfile?, private val tuning: Tuning = Tuning()) {

    /** Abgestimmt mit ConversationTest. Längen in Samples bei 16 kHz, Pausen in Häppchen von 10 ms. */
    class Tuning(
        val shortestWindow: Int = SAMPLE_RATE * 3 / 10,
        val longestWindow: Int = SAMPLE_RATE * 6 / 10,
        val shortPause: Int = 10,
        /** Ab diesem Vorsprung aller Hinweise zusammen (natürlicher Logarithmus) gilt eine Stimme als erkannt. */
        val threshold: Float = 1.2f,
        /** Dasselbe, solange nur Lautstärke und Stimmhöhe bekannt sind. */
        val quickThreshold: Float = 2.4f,
        val calibrated: Boolean = true,
        /** Anteil des neuesten Urteils am gleitenden Mittel; 1 = nur das neueste zählt. */
        val newestShare: Float = 0.5f,
        /** Im Gespräch passt die Stimme etwas schlechter zum Abdruck als beim Lernen. */
        val everydayFactor: Float = 0.9f,
        /** Wie viel Lautstärke und Höhe noch zählen, sobald der Stimmabdruck da ist. */
        val quickShare: Float = 0.5f,
        /** Vorschuss für die eigene Stimme nach einer ganz kurzen Pause; nach carryFrames ist er verbraucht. */
        val carry: Float = 3f,
        val carryFrames: Int = 25,
        /** Lernt die Stimme des Gegenübers mit und vergleicht beide direkt. */
        val learnPartner: Boolean = true,
    )

    @Volatile var talker = Talker.NOBODY
        private set
    /** Unsicher, aber eben noch hat die eigene Stimme gesprochen: dann lieber nur halb leise als ganz laut. */
    val justSpoke get() = talker == Talker.UNSURE && framesSinceSelf < RECENTLY
    /**
     * Nach einer ganz kurzen Pause spricht meist derselbe weiter. Dann bleibt die eigene Stimme leiser, bis etwas
     * dagegen spricht; sonst springt sie nach jedem Atemholen hoch.
     */
    val carryingOn get() = justSpoke && if (framesSinceSpeech > 0) framesSinceSelf <= SAME_VOICE_PAUSE else
        pauseBefore <= SAME_VOICE_PAUSE && speechFrames < DECIDED_BY && (speechFrames < GUESS_AFTER || lead >= AGAINST_SELF)
    @Volatile var lastSimilarity = 0f
        private set

    /** Vorsprung aller Hinweise für die eigene Stimme, auch solange noch nichts entschieden ist. */
    @Volatile internal var lead = 0f
        private set

    private val downsampler = Downsampler()
    private val pitchTracker = PitchTracker()
    private val frame = FloatArray(SAMPLES_PER_FRAME)
    private val history = FloatArray(tuning.longestWindow)
    private var historyEnd = 0L
    private var utteranceStart = 0L
    private var utteranceNumber = 0
    private var lastChecked = 0L
    private var framesSinceSpeech = LONG_PAUSE
    @Volatile private var framesSinceSelf = RECENTLY
    private var speechFrames = 0
    private var pauseBefore = RECENTLY
    private var utteranceLevel = 0f
    private var utterancePitch = Float.NaN
    private var voicedFrames = 0
    private var floorDecibel = -60f
    private var confirmed = false
    private var selfBefore = false
    private var similarityMean = Float.NaN
    private var networkLead = 0f
    private var carriedLead = 0f
    private var partner: FloatArray? = null
    private var partnerWindows = 0
    private var contrastMean = Float.NaN

    private val ownLevel = Trait(profile?.levelDecibel ?: Float.NaN, 5f, 10f)
    private val otherLevel = Trait(Float.NaN, 5f, 10f)
    private val ownPitch = Trait(profile?.pitch ?: Float.NaN, 0.16f, 0.6f)
    private val otherPitch = Trait(Float.NaN, 0.16f, 0.6f)

    /** Ein Merkmal, das sich laufend nachstellt. Solange es unbekannt ist, gilt eine breite Verteilung um den Vergleich. */
    private class Trait(private var middle: Float, private val spread: Float, private val unknownSpread: Float) {
        val known get() = !middle.isNaN()
        fun learn(value: Float) {
            if (!value.isNaN()) middle = if (known) middle + LEARNING * (value - middle) else value
        }

        fun fit(value: Float, center: Float): Float {
            val width = if (known) spread else unknownSpread
            val distance = (value - if (known) middle else center) / width
            // Der kleine Zusatz begrenzt, wie viel ein Ausreißer zählt.
            return ln(exp(-0.5f * distance * distance) / width + 0.05f / unknownSpread)
        }

        fun middle() = middle
    }

    /** Ein Häppchen von 10 ms bei 48 kHz. Liefert true, wenn darin gesprochen wird. */
    @Synchronized fun push(samples: ShortArray): Boolean {
        var energy = 0.0
        var filled = 0
        downsampler.process(samples) { value ->
            history[(historyEnd++ % history.size).toInt()] = value
            if (filled < frame.size) frame[filled++] = value
            energy += value * value
        }
        val level = (10 * log10(max(energy / (samples.size / 3), 1e-10))).toFloat()
        floorDecibel = if (level < floorDecibel) level else floorDecibel + FLOOR_RISE
        val speaking = level > max(floorDecibel + ABOVE_FLOOR, QUIETEST_SPEECH)
        val pitch = pitchTracker.track(frame)
        framesSinceSelf = when (talker) {
            Talker.SELF -> 0
            Talker.OTHER -> RECENTLY
            else -> framesSinceSelf + 1
        }

        if (!speaking) {
            framesSinceSpeech++
            if (framesSinceSpeech == tuning.shortPause && talker != Talker.NOBODY) {
                selfBefore = talker == Talker.SELF
                talker = Talker.UNSURE
            }
            if (framesSinceSpeech == LONG_PAUSE) talker = Talker.NOBODY
            return false
        }
        if (framesSinceSpeech >= tuning.shortPause) beginUtterance()
        framesSinceSpeech = 0
        speechFrames++
        utteranceLevel = if (speechFrames == 1) level else utteranceLevel + LEVEL_STEP * (level - utteranceLevel)
        if (!pitch.isNaN()) {
            voicedFrames++
            utterancePitch = if (voicedFrames == 1) pitch else utterancePitch + PITCH_STEP * (pitch - utterancePitch)
        }
        if (speechFrames >= GUESS_AFTER) decide()
        return true
    }

    private fun beginUtterance() {
        utteranceStart = historyEnd - SAMPLES_PER_FRAME
        utteranceNumber++
        lastChecked = 0
        pauseBefore = framesSinceSelf
        speechFrames = 0
        voicedFrames = 0
        utterancePitch = Float.NaN
        confirmed = false
        carriedLead = if (!selfBefore) 0f else
            tuning.carry * (1 - (framesSinceSpeech - tuning.shortPause) / (tuning.carryFrames - tuning.shortPause).toFloat()).coerceIn(0f, 1f)
        lead = carriedLead
        talker = Talker.UNSURE
        contrastMean = Float.NaN
        similarityMean = Float.NaN
        networkLead = 0f
    }

    /** Vorsprung der eigenen Stimme nach Lautstärke und Stimmhöhe. */
    private fun quickLead(): Float {
        var lead = 0f
        // Ohne Vergleich mit der anderen Stimme sagt die Lautstärke allein nichts.
        if (otherLevel.known) {
            lead += ownLevel.fit(utteranceLevel, utteranceLevel) - otherLevel.fit(utteranceLevel, utteranceLevel)
        }
        if (ownPitch.known && voicedFrames >= VOICED_ENOUGH) {
            lead += ownPitch.fit(utterancePitch, ownPitch.middle()) - otherPitch.fit(utterancePitch, ownPitch.middle())
        }
        return lead
    }

    private fun decide() {
        if (profile == null) return
        lead = if (confirmed) networkLead + tuning.quickShare * quickLead() else quickLead() + carriedLead
        val threshold = if (confirmed) tuning.threshold else tuning.quickThreshold
        talker = when {
            lead > threshold -> Talker.SELF
            lead < -threshold -> Talker.OTHER
            // Nach dem Urteil des Netzes bleibt es dazwischen, wie es ist, sonst springt die Lautstärke.
            // Eine bloße Vermutung hält dagegen nur, solange sie überzeugt.
            confirmed -> talker
            else -> Talker.UNSURE
        }
    }

    class Window(val samples: FloatArray, val utterance: Int)

    /** Das nächste Stück Sprache für das Netz oder null, wenn noch nicht genug Neues da ist. */
    /** every: frühestens nach so vielen Werten wieder. */
    @Synchronized fun nextWindow(every: Int = CHECK_EVERY): Window? {
        if (framesSinceSpeech >= tuning.shortPause) return null
        val available = min(historyEnd - utteranceStart, history.size.toLong()).toInt()
        if (available < tuning.shortestWindow || historyEnd - lastChecked < every) return null
        lastChecked = historyEnd
        val first = historyEnd - available
        return Window(FloatArray(available) { history[((first + it) % history.size).toInt()] }, utteranceNumber)
    }

    @Synchronized fun judge(window: Window, fingerprint: FloatArray) {
        val similarity = VoiceRecognizer.similarity(profile?.fingerprint ?: return, fingerprint)
        lastSimilarity = similarity
        if (window.utterance != utteranceNumber || framesSinceSpeech >= tuning.shortPause) return
        similarityMean = if (similarityMean.isNaN()) similarity
            else similarityMean + tuning.newestShare * (similarity - similarityMean)
        // Je kürzer das Stück, desto weniger ähnelt es dem eigenen und desto mehr fremden Abdrücken (gemessen).
        val completeness = min(1f, (window.samples.size / SAMPLE_RATE.toFloat() - 0.1f) / 0.4f)
        val typical = if (tuning.calibrated) profile.typicalSimilarity * tuning.everydayFactor else 0.45f
        val ownExpected = max(typical * (0.55f + 0.45f * completeness), 0.2f)
        val otherExpected = 0.2f - 0.12f * completeness
        val contrast = max(ownExpected - otherExpected, 0.08f)
        networkLead = (similarityMean - (ownExpected + otherExpected) / 2) * contrast / (SPREAD * SPREAD)
        partner?.takeIf { partnerWindows >= PARTNER_KNOWN }?.let { sum ->
            val difference = similarity - VoiceRecognizer.similarity(VoiceRecognizer.normalize(sum), fingerprint)
            contrastMean = if (contrastMean.isNaN()) difference else contrastMean + tuning.newestShare * (difference - contrastMean)
            // Der direkte Vergleich ist genauer, gilt aber nur für diese eine Person; deshalb zählt beides.
            networkLead = 0.5f * networkLead + DIRECT_WEIGHT * contrastMean * completeness.coerceAtLeast(0.5f)
        }
        val previous = talker
        val confirmedBefore = confirmed
        confirmed = true
        decide()
        // Erst zwei gleiche Urteile hintereinander verändern die gemerkten Merkmale.
        if (confirmedBefore && talker == previous && kotlin.math.abs(networkLead) > tuning.threshold) {
            if (talker == Talker.SELF && networkLead > 0) {
                ownLevel.learn(utteranceLevel)
                ownPitch.learn(utterancePitch)
            } else if (talker == Talker.OTHER && networkLead < 0) {
                otherLevel.learn(utteranceLevel)
                otherPitch.learn(utterancePitch)
                if (tuning.learnPartner) rememberPartner(fingerprint)
            }
        }
    }

    /** Nur im Speicher und nur, solange die App läuft. */
    private fun rememberPartner(fingerprint: FloatArray) {
        val sum = partner
        if (sum == null) partner = fingerprint.copyOf()
        else for (index in sum.indices) sum[index] = 0.97f * sum[index] + fingerprint[index]
        partnerWindows++
    }

    /** Lautstärke und Höhe der laufenden Äußerung, für das Lernen. */
    @Synchronized fun currentLevel() = utteranceLevel
    @Synchronized fun currentPitch() = utterancePitch

    companion object {
        private const val SAMPLE_RATE = SpeakerFeatures.SAMPLE_RATE
        private const val SAMPLES_PER_FRAME = SAMPLE_RATE / 100
        private const val CHECK_EVERY = SAMPLE_RATE / 10
        // Dauern in Häppchen von 10 ms
        private const val LONG_PAUSE = 60
        private const val GUESS_AFTER = 5
        private const val RECENTLY = 100
        /** Zählt erst ab shortPause, zusammen also eine Viertelsekunde. */
        private const val SAME_VOICE_PAUSE = 15
        private const val DECIDED_BY = 60
        private const val VOICED_ENOUGH = 3
        private const val FLOOR_RISE = 0.03f
        private const val ABOVE_FLOOR = 9f
        private const val QUIETEST_SPEECH = -62f
        private const val AGAINST_SELF = -0.5f
        private const val LEVEL_STEP = 0.1f
        private const val PITCH_STEP = 0.15f
        private const val LEARNING = 0.1f
        private const val SPREAD = 0.13f
        private const val PARTNER_KNOWN = 8
        private const val DIRECT_WEIGHT = 10f
    }
}

/** 48 kHz nach 16 kHz, mit Tiefpass gegen Spiegeltöne. */
class Downsampler {
    @PublishedApi internal val weights = run {
        val raw = DoubleArray(TAPS) { index ->
            val distance = index - (TAPS - 1) / 2.0
            val angle = 2 * PI * 7200 / 48000 * distance
            val bell = 0.54 - 0.46 * cos(2 * PI * index / (TAPS - 1))
            (if (distance == 0.0) 2 * PI * 7200 / 48000 else sin(angle) / distance) * bell
        }
        val total = raw.sum()
        FloatArray(TAPS) { (raw[it] / total).toFloat() }
    }
    @PublishedApi internal val memory = FloatArray(TAPS)
    @PublishedApi internal var position = 0
    @PublishedApi internal var phase = 0

    inline fun process(samples: ShortArray, emit: (Float) -> Unit) {
        for (sample in samples) {
            memory[position] = sample / 32768f
            position = (position + 1) % TAPS
            if (++phase == 3) {
                phase = 0
                var sum = 0f
                for (tap in 0 until TAPS) sum += weights[tap] * memory[(position + tap) % TAPS]
                emit(sum)
            }
        }
    }

    companion object {
        const val TAPS = 49
    }
}

/** Sammelt beim Lernen Sprache und bildet daraus das Stimmprofil. */
class VoiceLearner {
    private val fingerprints = mutableListOf<FloatArray>()
    private val levels = mutableListOf<Float>()

    private val pitches = mutableListOf<Float>()

    fun add(fingerprint: FloatArray, levelDecibel: Float, pitch: Float = Float.NaN) {
        if (!pitch.isNaN()) pitches += pitch
        fingerprints += fingerprint
        levels += levelDecibel
    }

    /**
     * Wie ähnlich ein Stück im Mittel dem Abdruck aus allen übrigen ist. Niedrig bei mehreren Stimmen, viel Lärm
     * oder wenn eine Stimme für das Netz schwer zu fassen ist.
     */
    fun steadiness(): Float {
        if (fingerprints.size < 2) return 0f
        val total = sum()
        return fingerprints.map { one ->
            VoiceRecognizer.similarity(one, VoiceRecognizer.normalize(FloatArray(one.size) { total[it] - one[it] }))
        }.average().toFloat()
    }

    private fun sum() =
        FloatArray(fingerprints[0].size) { index -> fingerprints.fold(0f) { total, one -> total + one[index] } }

    fun finish(): VoiceProfile {
        check(fingerprints.isNotEmpty()) { "Zu wenig Sprache gehört" }
        return VoiceProfile(
            VoiceRecognizer.normalize(sum()),
            levels.sorted()[levels.size / 2],
            if (pitches.isEmpty()) Float.NaN else pitches.sorted()[pitches.size / 2],
            steadiness(),
        )
    }
}

/** Senkt die Lautstärke weich ab und hebt sie weich wieder an. */
class Dimmer(sampleRate: Int) {
    private val fallStep = 1 / (0.03f * sampleRate)
    // Schnell genug, dass ein kurzes „ja“ nicht verschluckt wird.
    private val riseStep = 1 / (0.025f * sampleRate)
    private var factor = 1f

    fun process(samples: ShortArray, targetDecibel: Float) {
        val target = VoiceBooster.decibelToFactor(targetDecibel.toDouble()).toFloat()
        if (target == 1f && factor > 0.999f) {
            factor = 1f
            return
        }
        for (index in samples.indices) {
            factor += (if (target < factor) fallStep else riseStep) * (target - factor)
            samples[index] = (samples[index] * factor).toInt().toShort()
        }
    }
}
