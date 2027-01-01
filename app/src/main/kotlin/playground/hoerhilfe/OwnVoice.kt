package playground.hoerhilfe

import android.content.Context
import android.os.Process
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.math.min

/** Merkt sich das Stimmprofil auf dem Handy. */
class VoiceProfileStore(context: Context) {
    private val stored = context.getSharedPreferences("stimmprofil", Context.MODE_PRIVATE)

    fun load(): VoiceProfile? {
        val numbers = stored.getString("abdruck", null)?.split(" ")?.map { it.toFloat() } ?: return null
        return VoiceProfile(numbers.toFloatArray(), stored.getFloat("pegel", -40f), stored.getFloat("hoehe", Float.NaN),
            stored.getFloat("wiedererkennung", 0.5f),
            stored.getString("abdruckLang", null)?.split(" ")?.map { it.toFloat() }?.toFloatArray(),
            if (stored.getInt("entferntNetz", 0) == VoiceEraser.NETWORK) stored.getFloat("entfernt", Float.NaN) else Float.NaN)
    }

    fun save(profile: VoiceProfile) {
        stored.edit()
            .putString("abdruck", profile.fingerprint.joinToString(" "))
            .putString("abdruckLang", profile.longFingerprint?.joinToString(" "))
            .putFloat("entfernt", profile.erasedDecibel)
            .putInt("entferntNetz", VoiceEraser.NETWORK)
            .putFloat("pegel", profile.levelDecibel)
            .putFloat("hoehe", profile.pitch)
            .putFloat("wiedererkennung", profile.typicalSimilarity)
            .apply()
    }
}

/** Warum „Eigene Stimme entfernen“ gerade läuft oder nicht. */
enum class EraseState { OFF, RUNNING, STARTING, NOT_LEARNED, HARDLY_CAUGHT, TOO_SLOW, BROKEN }

/** Nach zu langsamem Rechnen erst eine Pause, dann ein neuer Versuch. Jede Pause dauert doppelt so lange, denn der Versuch ruckelt. */
class RetryPause(private val now: () -> Long = System::nanoTime) {
    @Volatile private var until = 0L
    private var minutes = 1
    @Volatile var active = false
        private set

    fun begin() {
        until = now() + minutes * 60_000_000_000L
        minutes = min(2 * minutes, 16)
        active = true
    }

    /** true, sobald ein neuer Versuch dran ist oder gar keine Pause war. */
    fun over(): Boolean {
        if (active && now() - until >= 0) active = false
        return !active
    }

    fun forget() {
        minutes = 1
        active = false
    }
}

/**
 * Lernt und erkennt die eigene Stimme neben dem Ton-Thread her. Das Netz rechnet in einem eigenen Thread,
 * damit es den Ton nie aufhält; dessen Verzögerung bleibt also gleich.
 */
class OwnVoice(private val context: Context, filterDelayMilliseconds: Int) {
    private val store = VoiceProfileStore(context)
    @Volatile private var running = true
    @Volatile private var detector = OwnVoiceDetector(null)
    @Volatile private var learnedFrames = 0
    @Volatile private var active = false
    @Volatile private var profile: VoiceProfile? = null
    /** Versuch „Eigene Stimme entfernen“; null, solange er aus ist oder noch lädt. */
    @Volatile private var eraser: VoiceEraser? = null
    @Volatile private var eraserBroken = false
    private val pause = RetryPause()
    /** Ist das gespeicherte Profil schon gelesen? Vorher sähe es aus, als wäre keine Stimme gelernt. */
    @Volatile private var loaded = false

    val eraseState get() = when {
        !Settings.eraseOwnVoice -> EraseState.OFF
        eraseMilliseconds != null -> EraseState.RUNNING
        !loaded -> EraseState.STARTING
        profile?.longFingerprint == null -> EraseState.NOT_LEARNED
        profile?.erasable != true -> EraseState.HARDLY_CAUGHT
        pause.active -> EraseState.TOO_SLOW
        eraserBroken -> EraseState.BROKEN
        else -> EraseState.STARTING
    }
    /** Was das Netz beim Prüfen nach dem Lernen schaffte. */
    val checkedDecibel get() = profile?.erasedDecibel ?: Float.NaN
    /** Die beim Lernen gehörte Sprache, 16 kHz, für den Abdruck aus langen Stücken. */
    private val learnedSpeech = FloatArray(FRAMES_TO_LEARN * SpeakerFeatures.SAMPLE_RATE / 100)
    @Volatile private var learnedSamples = 0
    /** Die letzten Sekunden ungefiltert, wie das Netz zum Entfernen sie hört; nur beim Lernen und nur im Speicher. */
    private var learnedRaw = ShortArray(0)
    @Volatile private var learnedRawEnd = 0
    private val downsampler = Downsampler()
    private val downsampled = FloatArray(SpeakerFeatures.SAMPLE_RATE / 100 + 1)

    /** Wie viel dB der Versuch gerade entfernt, für die Anzeige. */
    val shownRemovedDecibel get() = eraser?.shownRemovedDecibel ?: 0f
    val eraserSeconds get() = eraser?.runningSeconds ?: 0
    // Der Rauschfilter liefert den Ton später; so lange müssen auch die Werte warten.
    private val waiting = FloatArray(filterDelayMilliseconds / 10 + 1)
    private var waitingPosition = 0

    /** Vom Ton-Thread, je Häppchen nach erase: um wie viel dB das Netz den Ton, der jetzt aus dem Rauschfilter kommt, leiser gemacht hat. */
    fun removedNow(filtered: Boolean, erased: Boolean): Float {
        val now = if (erased) eraser?.removedDecibel ?: 0f else 0f
        waiting[waitingPosition] = now
        waitingPosition = (waitingPosition + 1) % waiting.size
        return if (filtered) waiting[waitingPosition] else now
    }

    /** Um wie viel dB die Ausgabe nach dem Entfernen zusätzlich leiser werden soll, mit eigenem Regler. */
    fun dimmingAfterErase(removedDecibel: Float) =
        eraser?.extraDimming(Settings.eraseDecibel, removedDecibel) ?: 0f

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
    val talker get() = when {
        eraseMilliseconds != null -> eraseTalker.talker
        profileKnown && active -> detector.talker
        else -> null
    }
    private val eraseTalker = EraseTalker()
    /** Merkt nur, ob nach dem Entfernen noch jemand spricht. */
    private val speechLeft = OwnVoiceDetector(null)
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
            if (learningPercent != null) keepRaw(samples)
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

    private fun openEraser(fingerprint: FloatArray, levelDecibel: Float): VoiceEraser {
        val model = context.assets.open("stimme_entfernen.onnx").use { it.readBytes() }
        val scale = context.assets.open("stimmen_skala.bin").use { it.readBytes() }.let { bytes ->
            FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
        }
        return VoiceEraser(model, fingerprint, levelDecibel, scale)
    }

    /** Lädt das Netz neben dem Ton her und gibt es wieder frei, wenn der Schalter aus ist. */
    private fun updateEraser() {
        val known = profile
        val wanted = Settings.eraseOwnVoice && known?.erasable == true && !eraserBroken && pause.over()
        val current = eraser
        if (!wanted && current != null) {
            eraser = null
            current.close()
        } else if (wanted && current == null) {
            try {
                eraser = openEraser(known!!.longFingerprint!!, known.levelDecibel)
            } catch (problem: Exception) {
                Log.e("Hoerhilfe", "Stimme entfernen lädt nicht", problem)
                eraserBroken = true
            }
        }
        if (!Settings.eraseOwnVoice) { // Aus- und wieder einschalten versucht es neu.
            eraserBroken = false
            pause.forget()
        }
    }

    /**
     * Vom Ton-Thread, je Häppchen. Liefert, um wie viel dB die Ausgabe jetzt leiser werden soll.
     * samples muss die eigene Stimme noch enthalten, sonst träfe das Erkennen nur andere; left ist, was nach dem Entfernen übrig ist.
     */
    fun listen(samples: ShortArray, left: ShortArray, erased: Boolean): Float {
        // Aus heißt aus, auch wenn das Netz gerade nicht läuft.
        active = Settings.dimOwnVoice || learningPercent != null
        val speaking = active && detector.push(samples)
        if (erased) eraser?.let {
            // Geklapper soll nicht als Sprache gelten, deshalb zählt der Ton nach dem Rauschfilter.
            val someone = speechLeft.push(left) || it.removedDecibel >= EraseTalker.EVEN
            eraseTalker.judge(it.removedDecibel, if (active) detector.lead else null, someone)
        }
        if (!active) return 0f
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

    private fun keepRaw(samples: ShortArray) {
        val raw = learnedRaw
        if (raw.size < samples.size) return
        samples.copyInto(raw, learnedRawEnd % raw.size)
        learnedRawEnd += samples.size
    }

    /** Vom Ton-Thread, wenn das Handy nicht mitkommt: eine Weile ohne das Netz weiter. */
    fun giveUpErasing() = pause.begin()

    /** Lässt das Netz über das eben Gelernte laufen: um wie viel dB wird die eigene Stimme leiser? NaN: Es rechnet hier gar nicht. */
    private fun tryOut(profile: VoiceProfile, recognizer: VoiceRecognizer): Float {
        val raw = learnedRaw
        val end = learnedRawEnd
        val sound = if (end < raw.size) raw.copyOf(end) else ShortArray(raw.size) { raw[(end + it) % raw.size] }
        return try {
            openEraser(profile.longFingerprint ?: return 0f, profile.levelDecibel).use { it.tryOut(sound, recognizer) }
        } catch (problem: Exception) {
            Log.e("Hoerhilfe", "Abdruck prüfen ging nicht", problem)
            Float.NaN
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
        loaded = true
        while (running) {
            if (Settings.learningRequested) {
                Settings.learningRequested = false
                learn(recognizer)
            }
            updateEraser()
            eraser?.board?.work(recognizer)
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
        learnedRaw = ShortArray(AudioEngine.SAMPLE_RATE * CHECKED_SECONDS)
        learnedRawEnd = 0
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
            val long = longFingerprint(recognizer)
            val profile = learner.finish().run {
                val unchecked = VoiceProfile(fingerprint, levelDecibel, pitch, typicalSimilarity, long)
                VoiceProfile(fingerprint, levelDecibel, pitch, typicalSimilarity, long, tryOut(unchecked, recognizer))
            }
            store.save(profile)
            use(profile)
            Settings.learningResult = context.getString(R.string.voice_learned, profile.typicalSimilarity) +
                "\n\n" + context.getString(when {
                    profile.erasedDecibel.isNaN() -> R.string.erase_broken
                    profile.erasable -> R.string.erase_good
                    else -> R.string.erase_poor
                }, profile.erasedDecibel)
        } else {
            store.load()?.let(::use)
            if (finished) Settings.learningResult =
                context.getString(R.string.learning_failed)
        }
        learningPercent = null
        learnedRaw = ShortArray(0)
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
        const val CHECKED_SECONDS = 6
        const val STEADY_ENOUGH = 0.40f
        /** Höchstens so viel dB leiser, solange unklar ist, wer spricht. Ein „ja“ bleibt damit gut hörbar. */
        const val HALF_DIMMED = 5f
        /** Dasselbe nach einer ganz kurzen Pause: Dann redet man meist selbst weiter. */
        const val CARRYING_ON = 15f
        /** Beim Lernen bleibt der Kopfhörer still, sonst stört das eigene Echo beim Vorlesen. */
        const val SILENCE = -60f
    }
}
