package playground.hoerhilfe

import android.content.Context
import android.os.Process
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.min

/** Merkt sich das Stimmprofil auf dem Handy. */
class VoiceProfileStore(context: Context) {
    private val stored = context.getSharedPreferences("stimmprofil", Context.MODE_PRIVATE)

    fun load(): VoiceProfile? {
        val numbers = stored.getString("abdruck", null)?.split(" ")?.map { it.toFloat() } ?: return null
        return VoiceProfile(numbers.toFloatArray(), stored.getFloat("pegel", -40f), stored.getFloat("hoehe", Float.NaN),
            stored.getFloat("wiedererkennung", 0.5f),
            stored.getString("abdruckLang", null)?.split(" ")?.map { it.toFloat() }?.toFloatArray())
    }

    fun save(profile: VoiceProfile) {
        stored.edit()
            .putString("abdruck", profile.fingerprint.joinToString(" "))
            .putString("abdruckLang", profile.longFingerprint?.joinToString(" "))
            .putFloat("pegel", profile.levelDecibel)
            .putFloat("hoehe", profile.pitch)
            .putFloat("wiedererkennung", profile.typicalSimilarity)
            .apply()
    }
}

/**
 * Lernt und erkennt die eigene Stimme neben dem Ton-Thread her. Das Netz rechnet in einem eigenen Thread,
 * damit es den Ton nie aufhält; dessen Verzögerung bleibt also gleich.
 */
class OwnVoice(private val context: Context) {
    private val store = VoiceProfileStore(context)
    @Volatile private var running = true
    @Volatile private var detector = OwnVoiceDetector(null)
    @Volatile private var learnedFrames = 0
    @Volatile private var active = false
    @Volatile private var profile: VoiceProfile? = null
    /** Versuch „Eigene Stimme entfernen“; null, solange er aus ist oder noch lädt. */
    @Volatile private var eraser: VoiceEraser? = null
    @Volatile private var eraserBroken = false
    /** Die beim Lernen gehörte Sprache, 16 kHz, für den Abdruck aus langen Stücken. */
    private val learnedSpeech = FloatArray(FRAMES_TO_LEARN * SpeakerFeatures.SAMPLE_RATE / 100)
    @Volatile private var learnedSamples = 0
    private val downsampler = Downsampler()
    private val downsampled = FloatArray(SpeakerFeatures.SAMPLE_RATE / 100 + 1)

    /** Rechenzeit des Versuchs je Häppchen; null, wenn er gerade nicht mitläuft. */
    @Volatile var eraseMilliseconds: Float? = null
        private set

    /** 0 bis 100 während des Lernens, sonst null. */
    @Volatile var learningPercent: Int? = null
        private set
    @Volatile var profileKnown = false
        private set
    @Volatile var computeMilliseconds = 0f
        private set
    @Volatile var failure: String? = null
        private set
    val talker get() = if (profileKnown && active) detector.talker else null
    val similarity get() = detector.lastSimilarity

    private val worker = thread(name = "Hörhilfe-Stimme") {
        try {
            Process.setThreadPriority(Process.THREAD_PRIORITY_DISPLAY)
            val model = context.assets.open("stimmerkennung.onnx").use { it.readBytes() }
            VoiceRecognizer(model).use(::work)
        } catch (problem: Throwable) {
            // Ohne Stimmerkennung läuft die Hörhilfe normal weiter.
            Log.e("Hoerhilfe", "Stimmerkennung ausgefallen", problem)
            failure = problem.message?.let { SoundWords.translate(context, it) } ?: problem.javaClass.simpleName
            learningPercent = null
            profileKnown = false
        }
    }

    /** Vom Ton-Thread, vor dem Rauschfilter. true: Die eigene Stimme ist schon herausgerechnet. */
    fun erase(samples: ShortArray): Boolean {
        val current = eraser
        if (current == null || !Settings.eraseOwnVoice || learningPercent != null) {
            eraseMilliseconds = null
            return false
        }
        val start = System.nanoTime()
        val done = try {
            current.process(samples)
        } catch (problem: Exception) {
            // Lieber mit der eigenen Stimme weiter als ohne Ton.
            Log.e("Hoerhilfe", "Stimme entfernen ausgefallen", problem)
            eraserBroken = true
            eraser = null
            false
        }
        val time = (System.nanoTime() - start) / 1e6f
        eraseMilliseconds = if (done) (eraseMilliseconds ?: time).let { it + 0.02f * (time - it) } else null
        return done
    }

    /** Lädt das Netz neben dem Ton her und gibt es wieder frei, wenn der Schalter aus ist. */
    private fun updateEraser() {
        val known = profile
        val wanted = Settings.eraseOwnVoice && known != null && !eraserBroken
        val current = eraser
        if (!wanted && current != null) {
            eraser = null
            current.close()
        } else if (wanted && current == null) {
            try {
                val model = context.assets.open("stimme_entfernen.onnx").use { it.readBytes() }
                eraser = VoiceEraser(model, known!!.longFingerprint ?: known.fingerprint, known.levelDecibel)
            } catch (problem: Exception) {
                Log.e("Hoerhilfe", "Stimme entfernen lädt nicht", problem)
                eraserBroken = true
            }
        }
        if (!Settings.eraseOwnVoice) eraserBroken = false // Aus- und wieder einschalten versucht es neu.
    }

    /** Vom Ton-Thread, je Häppchen. Liefert, um wie viel dB die Ausgabe jetzt leiser werden soll. */
    fun listen(samples: ShortArray, erased: Boolean = false): Float {
        // Ist die eigene Stimme schon heraus, würde das Erkennen nur noch andere treffen.
        active = !erased && (Settings.dimOwnVoice || learningPercent != null)
        if (!active) return 0f
        val speaking = detector.push(samples)
        if (learningPercent != null) {
            if (speaking) {
                keep(samples)
                learnedFrames++
            }
            return SILENCE
        }
        val current = detector
        return when {
            current.talker == Talker.SELF -> -Settings.dimDecibel
            current.carryingOn -> -min(Settings.dimDecibel, CARRYING_ON)
            current.justSpoke -> -min(Settings.dimDecibel / 2, HALF_DIMMED)
            else -> 0f
        }
    }

    private fun keep(samples: ShortArray) {
        var count = 0
        downsampler.process(samples) { value -> if (count < downsampled.size) downsampled[count++] = value }
        val start = learnedSamples
        for (index in 0 until min(count, learnedSpeech.size - start)) learnedSpeech[start + index] = downsampled[index]
        learnedSamples = min(start + count, learnedSpeech.size)
    }

    private fun longFingerprint(recognizer: VoiceRecognizer): FloatArray? {
        val piece = 3 * SpeakerFeatures.SAMPLE_RATE
        val prints = (0..learnedSamples - piece step piece).map { recognizer.fingerprint(learnedSpeech.copyOfRange(it, it + piece)) }
        if (prints.isEmpty()) return null
        return VoiceRecognizer.normalize(FloatArray(prints[0].size) { index -> prints.fold(0f) { sum, one -> sum + one[index] } })
    }

    private fun work(recognizer: VoiceRecognizer) {
        store.load()?.let(::use)
        while (running) {
            if (Settings.learningRequested) {
                Settings.learningRequested = false
                learn(recognizer)
            }
            updateEraser()
            val current = detector
            val window = if (profileKnown) current.nextWindow() else null
            if (window == null) Thread.sleep(10) else current.judge(window, measured(recognizer, window))
        }
    }

    private fun learn(recognizer: VoiceRecognizer) {
        val learner = VoiceLearner()
        val listening = OwnVoiceDetector(null)
        detector = listening
        learnedFrames = 0
        learnedSamples = 0
        learningPercent = 0
        Settings.learningResult = null
        while (running && learnedFrames < FRAMES_TO_LEARN && !Settings.learningCancelled) {
            learningPercent = 100 * learnedFrames / FRAMES_TO_LEARN
            val window = listening.nextWindow()
            if (window == null) Thread.sleep(10)
            else learner.add(measured(recognizer, window), listening.currentLevel(), listening.currentPitch())
        }
        val finished = learnedFrames >= FRAMES_TO_LEARN && running && !Settings.learningCancelled
        Settings.learningCancelled = false
        if (finished && learner.steadiness() >= STEADY_ENOUGH) {
            val profile = learner.finish().let {
                VoiceProfile(it.fingerprint, it.levelDecibel, it.pitch, it.typicalSimilarity, longFingerprint(recognizer))
            }
            store.save(profile)
            use(profile)
            Settings.learningResult = context.getString(R.string.voice_learned, profile.typicalSimilarity)
        } else {
            store.load()?.let(::use)
            if (finished) Settings.learningResult =
                context.getString(R.string.learning_failed)
        }
        learningPercent = null
    }

    private fun use(profile: VoiceProfile) {
        this.profile = profile
        // Das Netz wird mit dem neuen Abdruck frisch geladen.
        eraser?.let { old ->
            eraser = null
            old.close()
        }
        detector = OwnVoiceDetector(profile)
        profileKnown = true
    }

    private fun measured(recognizer: VoiceRecognizer, window: OwnVoiceDetector.Window): FloatArray {
        val start = System.nanoTime()
        val fingerprint = recognizer.fingerprint(window.samples)
        computeMilliseconds += 0.1f * ((System.nanoTime() - start) / 1e6f - computeMilliseconds)
        return fingerprint
    }

    fun stop() {
        running = false
        worker.join(2000)
        eraser?.close()
        eraser = null
    }

    private companion object {
        /** 10 Sekunden reine Sprache, Pausen zählen nicht. */
        const val FRAMES_TO_LEARN = 1000
        const val STEADY_ENOUGH = 0.40f
        /** Höchstens so viel dB leiser, solange unklar ist, wer spricht. Ein „ja“ bleibt damit gut hörbar. */
        const val HALF_DIMMED = 5f
        /** Dasselbe nach einer ganz kurzen Pause: Dann redet man meist selbst weiter. */
        const val CARRYING_ON = 15f
        /** Beim Lernen bleibt der Kopfhörer still, sonst stört das eigene Echo beim Vorlesen. */
        const val SILENCE = -60f
    }
}
