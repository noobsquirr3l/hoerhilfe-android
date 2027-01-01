package playground.hoerhilfe

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs

/**
 * Versuch: Das dritte Netz nimmt die gelernte Stimme aus dem Ton heraus und lässt alles andere stehen, auch wenn beide
 * gleichzeitig sprechen. Trainiert in eigene-stimme-entfernen, umgewandelt mit werkzeuge/stimme_entfernen_exportieren.py.
 *
 * levelDecibel: übliche Lautstärke der eigenen Stimme. Das Netz tut unter etwa -45 dB gar nichts mehr, deshalb hört es
 * die eigene Stimme immer gleich laut; die Ausgabe hat wieder die ursprüngliche Lautstärke.
 */
class VoiceEraser(model: ByteArray, fingerprint: FloatArray, levelDecibel: Float) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(1)
        // Ohne das wird das Rechnen in völliger Stille auf manchen Prozessoren sehr langsam.
        options.addConfigEntry("session.set_denormal_as_zero", "1")
        environment.createSession(model, options)
    }
    private val gain = VoiceBooster.decibelToFactor((TRAINED_LEVEL - levelDecibel).coerceIn(-20f, 40f).toDouble()).toFloat()

    private class Block(environment: OrtEnvironment, vararg shape: Long) {
        val values: FloatBuffer = ByteBuffer.allocateDirect(4 * shape.fold(1L, Long::times).toInt())
            .order(ByteOrder.nativeOrder()).asFloatBuffer()
        val tensor: OnnxTensor = OnnxTensor.createTensor(environment, values, shape)
    }

    private val sound = Block(environment, 1, FRAME.toLong())
    private val voice = Block(environment, 1, fingerprint.size.toLong()).also { it.values.put(fingerprint).rewind() }
    private val cleaned = Block(environment, 1, FRAME.toLong())
    // Zwei Sätze Gedächtnis: Aus dem einen wird gelesen, in den anderen geschrieben, danach tauschen sie.
    private val memories = List(2) {
        listOf(Block(environment, 1, FRAME.toLong()), Block(environment, 1, FRAME.toLong()), Block(environment, 2, 1, 256))
    }
    private val calls = List(2) { turn ->
        val (old, new) = memories[turn] to memories[1 - turn]
        mapOf("sound" to sound.tensor, "voice" to voice.tensor, "before" to old[0].tensor, "overlap" to old[1].tensor,
            "memory" to old[2].tensor) to
            mapOf("cleaned" to cleaned.tensor, "next_before" to new[0].tensor, "next_overlap" to new[1].tensor,
                "next_memory" to new[2].tensor)
    }
    private var turn = 0
    private var closed = false

    /** Ein Häppchen von 10 ms bei 48 kHz, wird überschrieben. false: Das Netz ist schon geschlossen, der Ton ist unverändert. */
    @Synchronized fun process(samples: ShortArray): Boolean {
        if (closed) return false
        for (index in samples.indices) sound.values.put(index, samples[index] / 32768f * gain)
        val (inputs, outputs) = calls[turn]
        session.run(inputs, emptySet(), outputs).close()
        turn = 1 - turn
        check(abs(cleaned.values.get(0)) < 1e6f) { "Das Netz liefert Unsinn" } // auch bei NaN falsch
        for (index in samples.indices) {
            samples[index] = Math.round(cleaned.values.get(index) / gain * 32768f).coerceIn(-32768, 32767).toShort()
        }
        return true
    }

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        (listOf(sound, voice, cleaned) + memories.flatten()).forEach { it.tensor.close() }
        session.close()
    }

    companion object {
        const val FRAME = 480
        /** So laut hört das Netz die eigene Stimme, in der Mitte dessen, was es vom Training kennt. */
        const val TRAINED_LEVEL = -26f
        /** Es braucht 20 ms Ton am Stück, also ein Häppchen mehr. */
        const val DELAY_MILLISECONDS = 10
    }
}
