package playground.hoerhilfe

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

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
    /**
     * Das Netz hat nur Stücke von 3 Sekunden gesehen, immer mit leerem Gedächtnis. Läuft es länger, bleibt es irgendwann bei
     * „das ist nicht die eigene Stimme“ hängen. Deshalb fängt es regelmäßig neu an; der Ton selbst läuft ohne Lücke weiter.
     * Das Netz der Versuchs-App hat mit ganzen Gesprächen geübt und läuft durch.
     */
    private var framesSinceFresh = 0
    private var closed = false
    // Die Ausgabe kommt ein Häppchen später, also gehört sie zur vorigen Eingabe.
    private var previousEnergy = 0f
    private var energyBefore = 0f
    private var energyAfter = 0f

    /** Um wie viel dB das Netz den Ton gerade leiser macht: nahe 0 bei anderen Stimmen, viel bei der eigenen allein. */
    @Volatile var removedDecibel = 0f
        private set
    /** Dasselbe über eine knappe halbe Sekunde gemittelt, Lautes zählt mehr: So sagt es, wer spricht. */
    @Volatile var calmlyRemovedDecibel = 0f
        private set
    private var calmBefore = 0f
    private var calmAfter = 0f
    /** Mittel der letzten Sekunden, für die Anzeige. Einzelne Häppchen kommen auf 37 dB, auch wenn man sich noch gut hört. */
    @Volatile var averageRemovedDecibel = 0f
        private set
    private var averageBefore = 0f
    private var averageAfter = 0f

    /** Ein Häppchen von 10 ms bei 48 kHz, wird überschrieben. false: Das Netz ist schon geschlossen, der Ton ist unverändert. */
    @Synchronized fun process(samples: ShortArray): Boolean {
        if (closed) return false
        var energy = 0f
        for (index in samples.indices) {
            val value = samples[index] / 32768f * gain
            sound.values.put(index, value)
            energy += value * value
        }
        if (++framesSinceFresh >= BuildConfig.FRESH_AFTER) {
            framesSinceFresh = 0
            val memory = memories[turn][2].values
            for (index in 0 until memory.capacity()) memory.put(index, 0f)
        }
        val (inputs, outputs) = calls[turn]
        session.run(inputs, emptySet(), outputs).close()
        turn = 1 - turn
        check(abs(cleaned.values.get(0)) < 1e6f) { "Das Netz liefert Unsinn" } // auch bei NaN falsch
        measure(energy / samples.size)
        for (index in samples.indices) {
            samples[index] = Math.round(cleaned.values.get(index) / gain * 32768f).coerceIn(-32768, 32767).toShort()
        }
        return true
    }

    private fun measure(energy: Float) {
        var after = 0f
        for (index in 0 until FRAME) after += cleaned.values.get(index).let { it * it }
        energyBefore += SMOOTHING * (previousEnergy - energyBefore)
        energyAfter += SMOOTHING * (after / FRAME - energyAfter)
        calmBefore += CALM * (previousEnergy - calmBefore)
        calmAfter += CALM * (after / FRAME - calmAfter)
        calmlyRemovedDecibel = if (calmBefore < QUIETEST) 0f else max(0f, 10 * log10(calmBefore / max(calmAfter, 1e-12f)))
        averageBefore += SLOW * (previousEnergy - averageBefore)
        averageAfter += SLOW * (after / FRAME - averageAfter)
        averageRemovedDecibel = if (averageBefore < QUIETEST) 0f else max(0f, 10 * log10(averageBefore / max(averageAfter, 1e-12f)))
        previousEnergy = energy
        // Bei bloßem Grundrauschen sagt der Vergleich nichts.
        removedDecibel = if (energyBefore < QUIETEST) 0f else max(0f, 10 * log10(energyBefore / max(energyAfter, 1e-12f)))
    }

    /** Um wie viel dB das Netz diesen Ton insgesamt leiser macht. Zum Prüfen eines frisch gelernten Abdrucks. */
    fun tryOut(sound: ShortArray): Float {
        var before = 0.0
        var after = 0.0
        for (start in 0..sound.size - FRAME step FRAME) {
            val frame = sound.copyOfRange(start, start + FRAME)
            for (value in frame) before += value.toDouble() * value
            process(frame)
            for (value in frame) after += value.toDouble() * value
        }
        return if (before == 0.0) 0f else max(0.0, 10 * log10(before / max(after, 1.0))).toFloat()
    }

    /**
     * Der Verstärker hebt Leises an und holte so den Rest der eigenen Stimme fast ganz zurück (22 dB weniger wurden 6 bis 10).
     * Deshalb wird es nach dem Verstärker noch einmal leiser, aber nur, wenn außer der eigenen Stimme kaum etwas da war.
     *
     * 0.23 und 0.24 schauten zusätzlich, wie laut der Rest ist, um Zwischenrufe zu schonen. Wer lauter sprach als beim Lernen,
     * hörte sich dann aber so laut wie die anderen.
     */
    fun extraDimming(dimDecibel: Float) = -dimDecibel * ((removedDecibel - FEW) / (NEARLY_ALL - FEW)).coerceIn(0f, 1f)

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        (listOf(sound, voice, cleaned) + memories.flatten()).forEach { it.tensor.close() }
        session.close()
    }

    companion object {
        const val FRAME = 480
        private const val SMOOTHING = 0.3f
        private const val CALM = 0.04f
        private const val SLOW = 0.005f
        /** 26 dB unter der üblichen Lautstärke der eigenen Stimme. */
        private const val QUIETEST = 6e-6f
        private const val FEW = 6f
        private const val NEARLY_ALL = 12f
        /** So laut hört das Netz die eigene Stimme, in der Mitte dessen, was es vom Training kennt. */
        const val TRAINED_LEVEL = -26f
        /** Ab so viel dB beim Prüfen taugt ein Abdruck, gemessen mit abdruck_pruefen.py. */
        const val WORKS_WELL = BuildConfig.WORKS_WELL
        /** Bei jedem Wechsel von stimme_entfernen.onnx in build.gradle.kts erhöhen: Was ein anderes Netz beim Prüfen schaffte, gilt nicht mehr. */
        const val NETWORK = BuildConfig.NETWORK
        /** Es braucht 20 ms Ton am Stück, also ein Häppchen mehr. */
        const val DELAY_MILLISECONDS = 10
    }
}
