package playground.hoerhilfe

import android.content.Context
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Build
import android.os.Process
import android.util.Log
import kotlin.concurrent.thread
import kotlin.math.max
import kotlin.math.min

/** Einstellungen der Oberfläche; der Ton-Thread liest sie laufend mit. Die Werte hier sind die aus Recommended. */
object Settings {
    @Volatile var filterEnabled = true
    @Volatile var suppressionDecibel = 30f
    @Volatile var gainDecibel = 12f
    @Volatile var clarityDecibel = 8f
    /** Siehe DeEsser. */
    @Volatile var softerSDecibel = 6f
    /** Klangregler ganz am Ende, siehe Warmth. */
    @Volatile var warmthDecibel = 6f
    @Volatile var multibandEnabled = true
    @Volatile var silenceReduced = true
    @Volatile var quietSpeech = true
    /** Ton über Oboe statt AudioRecord und AudioTrack. */
    @Volatile var directSound = true
    @Volatile var dimOwnVoice = true
    @Volatile var dimDecibel = 10f
    /** Eigene Stimme mit einem Netz herausrechnen statt alles leiser zu machen, siehe VoiceEraser. */
    @Volatile var eraseOwnVoice = true
    /** So viel dB zusätzlich leiser, wenn das Netz die eigene Stimme herausgenommen hat; eigener Regler, unabhängig von dimDecibel. */
    @Volatile var eraseDecibel = 30f

    // Verständigung zwischen Oberfläche und Lernen
    @Volatile var learningRequested = false
    @Volatile var learningCancelled = false
    @Volatile var learningResult: String? = null
}

/** Messwerte für die Anzeige. */
data class Measurement(
    val delayMilliseconds: Int?,
    val averageComputeMilliseconds: Float,
    val slowestComputeMilliseconds: Float,
    /** Kopfhörer lief leer: Der Ton kam zu spät. */
    val dropouts: Int,
    /** Weggelassene Häppchen von 10 ms, um Rückstand aufzuholen. */
    val skipped: Int,
    /** Welcher Tonweg wirklich läuft. */
    val path: String,
)

/** Mikrofon -> Rauschfilter -> Verstärker -> Kopfhörer, alles in einem Thread. */
class AudioEngine(
    private val context: Context,
    private val headphones: AudioDeviceInfo?,
    private val onFailure: (String) -> Unit,
) {
    @Volatile private var running = false
    @Volatile var measurement: Measurement? = null
        private set
    @Volatile var ownVoice: OwnVoice? = null
        private set
    private var worker: Thread? = null
    private var pathProblem: String? = null

    fun start() {
        running = true
        worker = thread(name = "Hörhilfe-Ton") {
            try {
                run()
            } catch (problem: Exception) {
                Log.e(TAG, "Ton abgebrochen", problem)
                onFailure(problem.message?.let { SoundWords.translate(context, it) } ?: problem.javaClass.simpleName)
            }
        }
    }

    fun stop() {
        running = false
        worker?.join(2000)
    }

    private var tooSlowForFilter = false

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        var next: NoiseFilter? = NoiseFilter.fitting(context)
        while (next != null) {
            val needsLight = run(next)
            next = if (needsLight && running) NoiseFilter(context, quick = false) else null
        }
    }

    /** Läuft bis zum Ausschalten. true: Das Handy ist für den schnellen Rauschfilter zu langsam, bitte mit dem leichten weiter. */
    private fun run(noiseFilter: NoiseFilter): Boolean {
        tooSlowForFilter = false
        try {
            val processing = Processing(noiseFilter, OwnVoice(context, noiseFilter.delayMilliseconds).also { ownVoice = it })
            // Beim Umschalten des Tonwegs geht es mit gelernter Stimme und eingeschwungenen Filtern weiter.
            var lost: String? = null
            while (running && !tooSlowForFilter) {
                val direct = Settings.directSound
                if (!direct) lost = null
                try {
                    openPath(direct, lost, noiseFilter.frameSize).use { path ->
                        loop(processing, path) { Settings.directSound == direct }
                    }
                } catch (problem: DirectSoundLost) {
                    // Weiter auf dem bisherigen Weg, bis der Schalter aus und wieder an ist.
                    Log.w(TAG, "Oboe ist ausgefallen", problem)
                    lost = "bisheriger, Oboe ist ausgefallen (${problem.message})"
                }
                measurement = null
            }
        } finally {
            ownVoice?.stop()
            ownVoice = null
            noiseFilter.release()
            measurement = null
        }
        return tooSlowForFilter
    }

    private fun openPath(direct: Boolean, lost: String?, frameSize: Int): SoundPath {
        // Das Handy liegt beim Gegenüber; das Mikrofon im Kabel hört vor allem den Träger selbst.
        val microphone = context.getSystemService(AudioManager::class.java).getDevices(AudioManager.GET_DEVICES_INPUTS)
            .firstOrNull { it.type == AudioDeviceInfo.TYPE_BUILTIN_MIC }
        pathProblem = lost
        if (direct && lost == null) {
            try {
                return DirectSoundPath(SAMPLE_RATE, frameSize, microphone, headphones, Build.VERSION.SDK_INT >= 29)
            } catch (problem: Exception) {
                Log.w(TAG, "Oboe geht nicht", problem)
                pathProblem = "bisheriger, Oboe geht nicht (${problem.message})"
            } catch (problem: UnsatisfiedLinkError) {
                Log.w(TAG, "Oboe fehlt", problem)
                pathProblem = "bisheriger, Oboe fehlt in dieser App"
            }
        }
        return ClassicSoundPath(microphone, headphones, frameSize)
    }

    /** Alles, was mit dem Ton rechnet, unabhängig vom Tonweg. */
    private class Processing(val noiseFilter: NoiseFilter, val ownVoice: OwnVoice) {
        private val dimmer = Dimmer(SAMPLE_RATE)
        private val booster = VoiceBooster(SAMPLE_RATE)
        private val deEsser = DeEsser(SAMPLE_RATE)
        private val warmth = Warmth(SAMPLE_RATE)
        private var suppression = Float.NaN
        private val original = ShortArray(noiseFilter.frameSize)
        var erased = false
            private set

        fun process(samples: ShortArray, filterEnabled: Boolean) {
            samples.copyInto(original)
            erased = ownVoice.erase(samples)
            if (filterEnabled) {
                if (suppression != Settings.suppressionDecibel) {
                    suppression = Settings.suppressionDecibel
                    noiseFilter.setSuppression(suppression)
                }
                noiseFilter.process(samples, Settings.quietSpeech)
            }
            val removed = ownVoice.removedNow(filterEnabled, erased)
            // Beide Schalter arbeiten für sich, der stärkere gilt. Läuft das Netz, erkennt „Eigene Stimme leiser“ am Ton davor.
            val left = if (filterEnabled) noiseFilter.voiceOnly else samples
            val dimming = min(ownVoice.listen(if (erased) original else left, left, erased),
                if (erased) ownVoice.dimmingAfterErase(removed) else 0f)
            booster.removedDecibel = removed
            booster.gainDecibel = Settings.gainDecibel
            booster.clarityDecibel = Settings.clarityDecibel
            booster.multibandEnabled = Settings.multibandEnabled
            booster.silenceReduced = Settings.silenceReduced
            booster.process(samples)
            deEsser.softerDecibel = Settings.softerSDecibel
            deEsser.process(samples)
            dimmer.process(samples, dimming)
            warmth.process(samples, Settings.warmthDecibel)
        }
    }

    private fun loop(processing: Processing, path: SoundPath, unchanged: () -> Boolean) {
        val samples = ShortArray(processing.noiseFilter.frameSize)
        var knownUnderruns = 0
        var skippedFrames = 0
        var slowSeconds = 0
        var computeSum = 0L
        var computeSlowest = 0L
        var frameCount = 0

        while (running && !tooSlowForFilter && unchanged()) {
            readFully(path, samples)

            val computeStart = System.nanoTime()
            val filterEnabled = Settings.filterEnabled
            processing.process(samples, filterEnabled)
            val computeTime = System.nanoTime() - computeStart
            computeSum += computeTime
            computeSlowest = max(computeSlowest, computeTime)

            path.write(samples)

            // Der Ausgabepuffer beginnt so klein wie möglich und wächst nur, wenn es Aussetzer gibt.
            val underruns = path.underruns
            if (underruns > knownUnderruns) {
                knownUnderruns = underruns
                path.growBuffer()
            }

            frameCount++
            if (frameCount == FRAMES_PER_MEASUREMENT) {
                measurement = Measurement(
                    path.delayMilliseconds?.plus(if (filterEnabled) processing.noiseFilter.delayMilliseconds else 0)
                        ?.plus(if (processing.erased) VoiceEraser.DELAY_MILLISECONDS else 0),
                    computeSum / 1e6f / frameCount,
                    computeSlowest / 1e6f,
                    knownUnderruns,
                    skippedFrames,
                    SoundWords.translate(context, pathProblem ?: path.description),
                )
                // Zuerst den schnellen Rauschfilter gegen den leichten tauschen, erst wenn das nicht reicht, ohne VoiceEraser weiter.
                // Nicht mitten im Lernen der Stimme, der Tausch finge es von vorn an.
                val canLighten = filterEnabled && processing.noiseFilter.quick && processing.ownVoice.learningPercent == null
                val slow = computeSum / 1e6f / frameCount > TOO_SLOW
                slowSeconds = if (slow && (canLighten || processing.erased)) slowSeconds + 1 else 0
                if (slowSeconds == GIVE_UP_AFTER) {
                    if (canLighten) {
                        Log.i(TAG, "Zu langsam für den schnellen Rauschfilter")
                        NoiseFilter.rememberTooSlow(context)
                        tooSlowForFilter = true
                    } else processing.ownVoice.giveUpErasing()
                    slowSeconds = 0
                }
                // Hat sich nach einem Hänger Ton angestaut, wird er verworfen, sonst bliebe die Verzögerung.
                var skip = path.framesToSkip()
                while (running && skip > 0) {
                    readFully(path, samples)
                    skippedFrames++
                    skip--
                }
                frameCount = 0
                computeSum = 0
                computeSlowest = 0
            }
        }
    }

    private fun readFully(path: SoundPath, samples: ShortArray) {
        var filled = 0
        while (filled < samples.size && running) filled += path.read(samples, filled, samples.size - filled)
    }

    companion object {
        private const val TAG = "Hoerhilfe"
        const val SAMPLE_RATE = 48000
        private const val FRAMES_PER_MEASUREMENT = 100
        /** Millisekunden Rechenzeit je Häppchen von 10 ms. Dauert es so viele Sekunden länger, wird es leichter gemacht. */
        private const val TOO_SLOW = 8.5f
        private const val GIVE_UP_AFTER = 3

        private val WIRED_TYPES = setOf(
            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET,
            AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE,
        )

        fun findHeadphones(context: Context): AudioDeviceInfo? =
            context.getSystemService(AudioManager::class.java)
                .getDevices(AudioManager.GET_DEVICES_OUTPUTS)
                .firstOrNull { it.type in WIRED_TYPES }
    }
}
