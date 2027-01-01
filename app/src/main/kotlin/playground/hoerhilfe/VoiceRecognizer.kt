package playground.hoerhilfe

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.FloatBuffer
import kotlin.math.sqrt

/** Das zweite Netz (3D-Speaker CAM++): macht aus einem Stück Sprache einen Stimmabdruck aus 192 Zahlen. */
class VoiceRecognizer(model: ByteArray, threads: Int = 1) : AutoCloseable {
    private val environment = OrtEnvironment.getEnvironment()
    private val session = OrtSession.SessionOptions().use { options ->
        options.setIntraOpNumThreads(threads)
        // Sonst drehen die Hilfsthreads zwischendurch leer und fressen Strom und Rechenzeit.
        if (threads > 1) options.addConfigEntry("session.intra_op.allow_spinning", "0")
        environment.createSession(model, options)
    }
    private val inputName = session.inputNames.first()
    private val speakerFeatures = SpeakerFeatures()

    /** Stimmabdruck mit Länge 1, damit sich zwei davon mit similarity vergleichen lassen. */
    fun fingerprint(samples: FloatArray): FloatArray {
        val features = speakerFeatures.compute(samples)
        val shape = longArrayOf(1, features.size.toLong() / SpeakerFeatures.BANDS, SpeakerFeatures.BANDS.toLong())
        OnnxTensor.createTensor(environment, FloatBuffer.wrap(features), shape).use { input ->
            session.run(mapOf(inputName to input)).use { result ->
                @Suppress("UNCHECKED_CAST")
                return normalize((result[0].value as Array<FloatArray>)[0])
            }
        }
    }

    override fun close() = session.close()

    companion object {
        fun normalize(vector: FloatArray): FloatArray {
            val length = sqrt(vector.sumOf { it.toDouble() * it }).toFloat()
            return FloatArray(vector.size) { vector[it] / length }
        }

        /** 1 = gleiche Stimme, um 0 = nichts gemeinsam. */
        fun similarity(first: FloatArray, second: FloatArray): Float {
            var sum = 0f
            for (index in first.indices) sum += first[index] * second[index]
            return sum
        }
    }
}
