package playground.hoerhilfe

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import ai.onnxruntime.TensorInfo
import android.content.Context
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.max

/**
 * Ein eigenes Netz nimmt die gelernte Stimme aus dem Ton heraus und lässt alles andere stehen, auch wenn beide
 * gleichzeitig sprechen. Umgewandelt mit werkzeuge/gespraechsnetz_exportieren.py. Es hat mit ganzen
 * Gesprächen geübt und merkt sich alles, solange die App läuft.
 *
 * levelDecibel: übliche Lautstärke der eigenen Stimme. Das Netz tut unter etwa -45 dB gar nichts mehr, deshalb hört es
 * die eigene Stimme immer gleich laut; die Ausgabe hat wieder die ursprüngliche Lautstärke.
 *
 * scale: Vergleichswerte für den Bordcomputer (VoiceBoard), der dem Netz sagt, wer die letzte Sekunde geklungen hat.
 */
class VoiceEraser(model: ByteArray, fingerprint: FloatArray, levelDecibel: Float, scale: FloatArray) : AutoCloseable {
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
    /** work muss ein anderer Thread als der Ton aufrufen. */
    val board = VoiceBoard(fingerprint, scale, "loudness" in session.outputNames)
    private val boardInput = Block(environment, 1, width("board"))
    private val loudness = if ("loudness" in session.outputNames) Block(environment, 1, VoiceBoard.BINS.toLong()) else null
    private val newestLoudness = loudness?.let { FloatArray(VoiceBoard.BINS) }
    private val heard = Block(environment, 1, VoiceBoard.HOP.toLong())
    private val newest = FloatArray(VoiceBoard.HOP)
    /** So viel reicht das Netz zusätzlich von Häppchen zu Häppchen weiter; das steht im Netz selbst. */
    private val pastSize = width("past")
    // Zwei Sätze Gedächtnis: Aus dem einen wird gelesen, in den anderen geschrieben, danach tauschen sie.
    private val memories = List(2) {
        listOf(Block(environment, 1, FRAME.toLong()), Block(environment, 1, FRAME.toLong()), Block(environment, 2, 1, 256),
            Block(environment, 1, pastSize))
    }
    private val calls = List(2) { turn ->
        val (old, new) = memories[turn] to memories[1 - turn]
        mapOf("sound" to sound.tensor, "voice" to voice.tensor, "before" to old[0].tensor, "overlap" to old[1].tensor,
            "memory" to old[2].tensor, "board" to boardInput.tensor, "past" to old[3].tensor) to
            mapOf("cleaned" to cleaned.tensor, "next_before" to new[0].tensor, "next_overlap" to new[1].tensor,
                "next_memory" to new[2].tensor, "next_past" to new[3].tensor, "heard" to heard.tensor) +
                (loudness?.let { mapOf("loudness" to it.tensor) } ?: emptyMap())
    }
    private var turn = 0
    private fun width(input: String) = (session.inputInfo[input]?.info as? TensorInfo)?.shape?.get(1) ?: 1L
    /** So lange läuft dieses Netz schon ohne Neustart. Fängt die App es neu an, beginnt auch die Zeit bei 0. */
    @Volatile var runningSeconds = 0
        private set
    private var frames = 0
    private var closed = false
    // Die Ausgabe kommt ein Häppchen später, also gehört sie zur vorigen Eingabe.
    private var previousEnergy = 0f
    private var energyBefore = 0f
    private var energyAfter = 0f

    /** Um wie viel dB das Netz den Ton gerade leiser macht: nahe 0 bei anderen Stimmen, viel bei der eigenen allein. */
    @Volatile var removedDecibel = 0f
        private set
    private val shown = ShownDecibel()
    /** Für die Anzeige, siehe ShownDecibel. */
    val shownRemovedDecibel get() = shown.decibel

    /** Ein Häppchen von 10 ms bei 48 kHz, wird überschrieben. false: Das Netz ist schon geschlossen, der Ton ist unverändert. */
    @Synchronized fun process(samples: ShortArray): Boolean {
        if (closed) return false
        var energy = 0f
        for (index in samples.indices) {
            val value = samples[index] / 32768f * gain
            sound.values.put(index, value)
            energy += value * value
        }
        board.current().forEachIndexed { index, value -> boardInput.values.put(index, value) }
        val (inputs, outputs) = calls[turn]
        session.run(inputs, emptySet(), outputs).close()
        turn = 1 - turn
        for (index in newest.indices) newest[index] = heard.values.get(index)
        if (newestLoudness != null) for (index in newestLoudness.indices) newestLoudness[index] = loudness!!.values.get(index)
        board.push(newest, newestLoudness)
        check(abs(cleaned.values.get(0)) < 1e6f) { "Das Netz liefert Unsinn" } // auch bei NaN falsch
        measure(energy / samples.size)
        runningSeconds = ++frames / 100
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
        shown.follow(previousEnergy, after / FRAME)
        previousEnergy = energy
        // Bei bloßem Grundrauschen sagt der Vergleich nichts.
        removedDecibel = if (energyBefore < QUIETEST) 0f else max(0f, 10 * log10(energyBefore / max(energyAfter, 1e-12f)))
    }

    /** Um wie viel dB das Netz diesen Ton insgesamt leiser macht. Zum Prüfen eines frisch gelernten Abdrucks. */
    fun tryOut(sound: ShortArray, recognizer: VoiceRecognizer? = null): Float {
        // Dieses Netz kommt erst in Fahrt, wenn es die Stimme ein paar Sekunden gehört hat; geprüft wird, was es danach schafft.
        run(sound, recognizer)
        return run(sound, recognizer)
    }

    private fun run(sound: ShortArray, recognizer: VoiceRecognizer?): Float {
        var before = 0.0
        var after = 0.0
        for (start in 0..sound.size - FRAME step FRAME) {
            val frame = sound.copyOfRange(start, start + FRAME)
            for (value in frame) before += value.toDouble() * value
            process(frame)
            if (recognizer != null) board.work(recognizer)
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
    fun extraDimming(dimDecibel: Float, removedDecibel: Float = this.removedDecibel) = -dimDecibel * ((removedDecibel - FEW) / (NEARLY_ALL - FEW)).coerceIn(0f, 1f)

    @Synchronized override fun close() {
        if (closed) return
        closed = true
        (listOfNotNull(sound, voice, cleaned, boardInput, heard, loudness) + memories.flatten()).forEach { it.tensor.close() }
        session.close()
    }

    companion object {
        fun open(context: Context, fingerprint: FloatArray, levelDecibel: Float): VoiceEraser {
            val model = context.assets.open("stimme_entfernen.onnx").use { it.readBytes() }
            val scale = context.assets.open("stimmen_skala.bin").use { it.readBytes() }.let { bytes ->
                FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
            }
            return VoiceEraser(model, fingerprint, levelDecibel, scale)
        }

        const val FRAME = 480
        private const val SMOOTHING = 0.3f
        /** 26 dB unter der üblichen Lautstärke der eigenen Stimme. */
        internal const val QUIETEST = 6e-6f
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
