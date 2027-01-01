package playground.hoerhilfe

import android.content.Context
import android.util.Log
import com.kaleyra.noise_filter.model_loader.DeepFilterModelLoader
import com.rikorose.deepfilternet.NativeDeepFilterNet
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Das neuronale Netz (DeepFilterNet): trennt Sprache von Umgebungsgeräuschen, in Häppchen von 10 ms.
 *
 * quick: die Fassung mit 10 statt 30 ms Verzögerung. Sie rechnet etwa doppelt so lange; schafft das Handy das nicht, wechselt
 * AudioEngine auf die leichte.
 */
class NoiseFilter(context: Context, val quick: Boolean = true) {
    val delayMilliseconds = if (quick) 10 else 30

    private val network = if (!quick) NativeDeepFilterNet(context) else
        NativeDeepFilterNet(context, modelLoader = object : DeepFilterModelLoader {
            override suspend fun load(context: Context) = context.assets.open("rauschfilter.bin").use { it.readBytes() }
        })
    private val frameBuffer: ByteBuffer

    /** Länge eines Häppchens in Samples. */
    val frameSize: Int

    // Wartet, bis das Netz geladen ist. Nicht im Haupt-Thread aufrufen.
    init {
        val loaded = CountDownLatch(1)
        network.onModelLoaded { loaded.countDown() }
        check(loaded.await(20, TimeUnit.SECONDS)) { "Das Netz ließ sich nicht laden" }
        network.setAttenuationLimit(100f)
        val frameBytes = network.frameLength.toInt()
        frameSize = frameBytes / 2
        frameBuffer = ByteBuffer.allocateDirect(frameBytes).order(ByteOrder.LITTLE_ENDIAN)
    }

    /** Nach process: der Ton ohne jede Umgebung, egal wie stark gedämpft wird. Für die Stimmerkennung. */
    val voiceOnly = ShortArray(frameSize)
    private var remaining = 0f
    // Das Netz gibt den Ton verzögert aus; so lange muss auch das Original warten.
    private val original = ShortArray(AudioEngine.SAMPLE_RATE / 1000 * delayMilliseconds + frameSize)
    private var position = 0

    private val helper = QuietSpeechHelper(frameSize, AudioEngine.SAMPLE_RATE / 1000 * delayMilliseconds)

    /** Höchste Dämpfung der Umgebung in dB: 0 lässt alles durch, 100 entfernt so viel wie möglich. */
    fun setSuppression(decibel: Float) {
        remaining = if (decibel >= 100) 0f else VoiceBooster.decibelToFactor(-decibel.toDouble()).toFloat()
    }

    /** quietSpeech: siehe QuietSpeechHelper. */
    fun process(samples: ShortArray, quietSpeech: Boolean) {
        for (index in samples.indices) original[(position + index) % original.size] = samples[index]
        position = (position + samples.size) % original.size
        helper.before(samples, quietSpeech)
        frameBuffer.clear()
        frameBuffer.asShortBuffer().put(samples)
        network.processFrame(frameBuffer)
        frameBuffer.rewind()
        frameBuffer.asShortBuffer().get(samples)
        helper.after(samples)
        samples.copyInto(voiceOnly)
        // position zeigt jetzt auf den ältesten Wert, also genau den, der zur Ausgabe des Netzes gehört.
        for (index in samples.indices) {
            val before = original[(position + index) % original.size]
            samples[index] = Math.round(samples[index] * (1 - remaining) + before * remaining).coerceIn(-32768, 32767).toShort()
        }
    }

    fun release() = network.release()

    /** Welche Fassung das Handy schafft. Entschieden wird im Betrieb: Mit Sprache rechnet das Netz viel länger als mit bloßem Rauschen. */
    companion object {
        /** So oft muss der schnelle Filter zu langsam gewesen sein, damit die App gleich mit dem leichten anfängt. */
        private const val OFTEN = 2

        // Mit jeder neuen Version der App darf es der schnelle Filter wieder versuchen.
        private fun key() = "zu_langsam_${BuildConfig.VERSION_CODE}"
        private fun memory(context: Context) = context.getSharedPreferences("rauschfilter", Context.MODE_PRIVATE)

        fun fitting(context: Context): NoiseFilter {
            if (memory(context).getInt(key(), 0) >= OFTEN) return NoiseFilter(context, quick = false)
            return try {
                NoiseFilter(context)
            } catch (problem: Exception) {
                Log.w("Hoerhilfe", "Der schnelle Rauschfilter lädt nicht", problem)
                NoiseFilter(context, quick = false)
            }
        }

        fun rememberTooSlow(context: Context) = memory(context).run { edit().putInt(key(), getInt(key(), 0) + 1).apply() }
    }
}
