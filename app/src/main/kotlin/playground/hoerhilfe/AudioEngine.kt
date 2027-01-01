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
    /** Nur der Ersatz für Handys, auf denen eraseOwnVoice nicht läuft: Es ist immer höchstens eins von beiden an, siehe die beiden choose-Funktionen. */
    @Volatile var dimOwnVoice = false
    @Volatile var dimDecibel = 10f
    /** Eigene Stimme mit einem Netz herausrechnen statt alles leiser zu machen, siehe VoiceEraser. */
    @Volatile var eraseOwnVoice = true
    /** So viel dB zusätzlich leiser, wenn das Netz die eigene Stimme herausgenommen hat; eigener Regler, unabhängig von dimDecibel. */
    @Volatile var eraseDecibel = 30f

    // Verständigung zwischen Oberfläche und Lernen
    @Volatile var learningRequested = false
    @Volatile var learningCancelled = false
    @Volatile var learningResult: String? = null

    fun chooseErasing(on: Boolean) {
        eraseOwnVoice = on
        if (on) dimOwnVoice = false
    }

    fun chooseDimming(on: Boolean) {
        dimOwnVoice = on
        if (on) eraseOwnVoice = false
    }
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

    /** Für die eigene Stimme bleibt auf diesem Handy zu wenig Rechenzeit; das Netz läuft trotzdem, kann aber stottern. */
    @Volatile var tooSlow = false
        private set

    /** Nur für die Versuchs-App: womit gerade gerechnet wird. */
    @Volatile var effortNote = ""
        private set

    private fun run() {
        Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
        val fitting = EffortMemory(context).fitting { running }
        if (!running) return
        tooSlow = fitting.tooSlow
        val effort = fitting.effort
        val noiseFilter = NoiseFilter.open(context, effort.quickFilter)
        var processing: Processing? = null
        try {
            val current = Processing(noiseFilter, OwnVoice(context, noiseFilter.delayMilliseconds, slowPhone = effort == Effort.LIGHT_FILTER).also { ownVoice = it }, effort)
            processing = current
            // Beim Umschalten des Tonwegs geht es mit gelernter Stimme und eingeschwungenen Filtern weiter.
            var lost: String? = null
            while (running) {
                val direct = Settings.directSound
                if (!direct) lost = null
                try {
                    openPath(direct, lost, noiseFilter.frameSize).use { path ->
                        loop(current, path) { Settings.directSound == direct }
                    }
                } catch (problem: DirectSoundLost) {
                    // Weiter auf dem bisherigen Weg, bis der Schalter aus und wieder an ist.
                    Log.w(TAG, "Oboe ist ausgefallen", problem)
                    lost = "bisheriger, Oboe ist ausgefallen (${problem.message})"
                }
                measurement = null
            }
        } finally {
            processing?.close()
            ownVoice?.stop()
            ownVoice = null
            noiseFilter.release()
            measurement = null
        }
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

    /**
     * Alles, was mit dem Ton rechnet, unabhängig vom Tonweg. Mit zwei Kernen filtert der zweite das vorige Häppchen, während
     * hier schon das Netz für die eigene Stimme das neue rechnet.
     */
    internal class Processing(val noiseFilter: NoiseFilter, val ownVoice: OwnVoice, val effort: Effort) : AutoCloseable {
        private val dimmer = Dimmer(SAMPLE_RATE)
        private val booster = VoiceBooster(SAMPLE_RATE)
        private val deEsser = DeEsser(SAMPLE_RATE)
        private val warmth = Warmth(SAMPLE_RATE)
        private var suppression = Float.NaN

        /** Ein Häppchen auf dem Weg vom Netz für die eigene Stimme zum Rauschfilter und was dazu gehört. */
        private class Slice(size: Int) {
            val samples = ShortArray(size)
            val original = ShortArray(size)
            var filtered = false
            var erased = false
            var removed = 0f
        }
        private var coming = Slice(noiseFilter.frameSize)
        private var filtering = Slice(noiseFilter.frameSize)
        private val secondCore = if (!effort.twoCores) null else SecondCore({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            FastCores.use()
        }) { filter(filtering) }
        private var coresAsked = false
        var erased = false
            private set
        /** Rechenzeit des Rauschfilters für ein Häppchen, geglättet. */
        var filterMilliseconds = 0f
            private set
        val delayMilliseconds get() = if (effort.twoCores) FRAME_MILLISECONDS else 0
        var onFastCores = false
            private set

        private fun filter(slice: Slice) {
            if (!slice.filtered) return
            if (suppression != Settings.suppressionDecibel) {
                suppression = Settings.suppressionDecibel
                noiseFilter.setSuppression(suppression)
            }
            val start = System.nanoTime()
            noiseFilter.process(slice.samples, Settings.quietSpeech)
            filterMilliseconds += 0.02f * ((System.nanoTime() - start) / 1e6f - filterMilliseconds)
        }

        private fun erase(slice: Slice, samples: ShortArray, filterEnabled: Boolean) {
            samples.copyInto(slice.original)
            samples.copyInto(slice.samples)
            slice.filtered = filterEnabled
            slice.erased = ownVoice.erase(slice.samples)
            slice.removed = ownVoice.removedNow(filterEnabled, slice.erased)
            erased = slice.erased
        }

        fun process(samples: ShortArray, filterEnabled: Boolean) {
            if (secondCore == null) {
                erase(coming, samples, filterEnabled)
                filter(coming)
                finish(coming)
                coming.samples.copyInto(samples)
                return
            }
            if (!coresAsked) {
                coresAsked = true
                onFastCores = FastCores.use()
            }
            secondCore.begin()
            try {
                erase(coming, samples, filterEnabled)
            } finally {
                secondCore.await()
            }
            finish(filtering)
            filtering.samples.copyInto(samples)
            coming = filtering.also { filtering = coming }
        }

        override fun close() {
            secondCore?.close()
        }

        /** Rechenzeit für alles nach den Netzen, geglättet. */
        var soundMilliseconds = 0f
            private set

        private fun finish(slice: Slice) {
            val start = System.nanoTime()
            val samples = slice.samples
            val removed = slice.removed
            // Beide Schalter arbeiten für sich, der stärkere gilt. Läuft das Netz, erkennt „Eigene Stimme leiser“ am Ton davor.
            val left = if (slice.filtered) noiseFilter.voiceOnly else samples
            val dimming = min(ownVoice.listen(if (slice.erased) slice.original else left, left, slice.erased),
                if (slice.erased) ownVoice.dimmingAfterErase(removed) else 0f)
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
            soundMilliseconds += 0.02f * ((System.nanoTime() - start) / 1e6f - soundMilliseconds)
        }
    }

    private fun loop(processing: Processing, path: SoundPath, unchanged: () -> Boolean) {
        val samples = ShortArray(processing.noiseFilter.frameSize)
        var knownUnderruns = 0
        var skippedFrames = 0
        var computeSum = 0L
        var computeSlowest = 0L
        var frameCount = 0

        while (running && unchanged()) {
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
                        ?.plus(if (processing.erased) VoiceEraser.DELAY_MILLISECONDS else 0)?.plus(processing.delayMilliseconds),
                    computeSum / 1e6f / frameCount,
                    computeSlowest / 1e6f,
                    knownUnderruns,
                    skippedFrames,
                    SoundWords.translate(context, pathProblem ?: path.description),
                )
                effortNote = "%s, Filter %.1f ms, DSP %.1f ms%s".format(processing.effort, processing.filterMilliseconds, processing.soundMilliseconds,
                    if (processing.onFastCores) ", schnelle Kerne" else "") + ", Erkennung %.0f ms".format(processing.ownVoice.computeMilliseconds)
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
        const val FRAME_MILLISECONDS = 10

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
