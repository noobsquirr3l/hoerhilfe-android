package playground.hoerhilfe

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Callable
import java.util.concurrent.Executors
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Schreibt je Häppchen mit, was Netz und Stimmerkennung in ganzen Gesprächen tun, um den Regler dazwischen abzustimmen.
 * Nur auf Wunsch: GESPRAECHE=<Ordner aus reglertest_machen.py>. Ohne Rauschfilter, den gibt es nur auf dem Handy.
 */
class ControllerTraceTest {
    private fun shorts(file: File) = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { ShortArray(it.remaining()).also(it::get) }
    /** 16 auf 48 kHz, in Häppchen von 10 ms. */
    private fun frames(sound: ShortArray) = List(sound.size / 160) { number ->
        ShortArray(480) { place ->
            val at = number * 160 + place / 3
            val next = sound[minOf(at + 1, sound.size - 1)]
            (sound[at] + (next - sound[at]) * (place % 3) / 3f).toInt().toShort()
        }
    }
    private fun energy(frame: ShortArray) = frame.fold(0f) { sum, value -> sum + value.toFloat() * value } / frame.size

    @Test fun trace() {
        val folder = File(System.getenv("GESPRAECHE") ?: "")
        assumeTrue(folder.resolve("0_0_lernen.pcm").exists())
        val model = File(System.getenv("NETZ") ?: "src/main/assets/stimme_entfernen.onnx").readBytes()
        val scale = ByteBuffer.wrap(File("src/main/assets/stimmen_skala.bin").readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().let { FloatArray(it.remaining()).also(it::get) }
        val recognition = File("src/main/assets/stimmerkennung.onnx").readBytes()
        val pool = Executors.newFixedThreadPool(12)
        val jobs = folder.listFiles()!!.filter { it.name.endsWith("_lernen.pcm") }.map { file -> pool.submit(Callable {
            VoiceRecognizer(recognition).use { recognizer ->
                val sound = shorts(file)
                val profile = learn(recognizer, frames(sound))
                val pieces = List(3) { part -> recognizer.fingerprint(FloatArray(48000) { sound[part * 48000 + it] / 32768f }) }
                val long = VoiceRecognizer.normalize(FloatArray(pieces[0].size) { index -> pieces.fold(0f) { sum, one -> sum + one[index] } })
                for (kind in 0..1) {
                    val name = file.name.replace("lernen.pcm", "$kind")
                    folder.resolve("$name.spur").writeBytes(converse(recognizer, profile, VoiceEraser(model, long, profile.levelDecibel, scale), frames(shorts(folder.resolve("$name.pcm")))))
                }
            }
        }) }
        jobs.forEach { it.get() }
        pool.shutdown()
    }

    private fun learn(recognizer: VoiceRecognizer, frames: List<ShortArray>): VoiceProfile {
        val detector = OwnVoiceDetector(null)
        val learner = VoiceLearner()
        for (frame in frames) {
            detector.push(frame)
            detector.nextWindow()?.let { learner.add(recognizer.fingerprint(it.samples), detector.currentLevel(), detector.currentPitch()) }
        }
        return learner.finish()
    }

    private fun converse(recognizer: VoiceRecognizer, profile: VoiceProfile, eraser: VoiceEraser, frames: List<ShortArray>): ByteArray = eraser.use {
        val detector = OwnVoiceDetector(profile)
        val waiting = ArrayDeque<Triple<Int, OwnVoiceDetector.Window, FloatArray>>()
        val trace = ByteBuffer.allocate(frames.size * 8 * 4).order(ByteOrder.LITTLE_ENDIAN)
        frames.forEachIndexed { number, original ->
            val speaking = detector.push(original)
            // Das Netz der Stimmerkennung braucht auf dem Handy bis zu 50 ms.
            while (waiting.isNotEmpty() && waiting.first().first <= number) waiting.removeFirst().let { detector.judge(it.second, it.third) }
            detector.nextWindow()?.let { waiting += Triple(number + 5, it, recognizer.fingerprint(it.samples)) }
            val frame = original.copyOf()
            eraser.process(frame)
            eraser.board.work(recognizer)
            for (value in listOf(energy(original), energy(frame), eraser.removedDecibel, detector.talker.ordinal.toFloat(),
                if (detector.carryingOn) 1f else 0f, if (detector.justSpoke) 1f else 0f, detector.lead, if (speaking) 1f else 0f)) trace.putFloat(value)
        }
        trace.array()
    }
}
