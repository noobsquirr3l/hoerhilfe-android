package playground.hoerhilfe

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.log10
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Wie ConversationTest, aber mit laufendem Fernseher. Läuft nur, wenn ausgabe/fernsehen vorhanden ist (siehe README). */
class TelevisionTest {
    private val folder = File("../ausgabe/fernsehen")

    private fun read(name: String): List<ShortArray> {
        val bytes = File(folder, name).readBytes()
        val samples = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        return (0..samples.size - 480 step 480).map { samples.copyOfRange(it, it + 480) }
    }

    private val known = java.util.concurrent.ConcurrentHashMap<List<Int>, FloatArray>()

    private fun fingerprint(recognizer: VoiceRecognizer, samples: FloatArray) =
        known.getOrPut(listOf(samples.size, samples.contentHashCode(), samples.copyOf(samples.size / 2).contentHashCode())) {
            recognizer.fingerprint(samples)
        }

    /** Zählt je Abschnitt: eigene Stimme, Fernseher in den ersten 15 s, Fernseher danach. */
    private class Counts {
        val dimmed = IntArray(3)
        val total = IntArray(3)
        val held = DoubleArray(3)
        fun share(kind: Int) = 100 * dimmed[kind] / total[kind].coerceAtLeast(1)
        fun loss(kind: Int) = held[kind] / total[kind].coerceAtLeast(1)
    }

    private fun watch(recognizer: VoiceRecognizer, number: String, tuning: OwnVoiceDetector.Tuning): Counts {
        val listening = OwnVoiceDetector(null, tuning)
        val learner = VoiceLearner()
        for (frame in read("${number}_lernen.raw").take(1000)) {
            listening.push(frame)
            listening.nextWindow()?.let { learner.add(fingerprint(recognizer, it.samples), listening.currentLevel(), listening.currentPitch()) }
        }
        val detector = OwnVoiceDetector(learner.finish(), tuning)
        val reducer = SilenceReducer(48000)
        val factors = DoubleArray(480)
        val counts = Counts()
        val truth = File(folder, "${number}_wahrheit.raw").readBytes()
        val pending = ArrayDeque<Triple<Int, OwnVoiceDetector.Window, FloatArray>>()
        read("${number}_gespraech.raw").take(truth.size).forEachIndexed { index, frame ->
            detector.push(frame)
            while (pending.isNotEmpty() && pending.first().first <= index) pending.removeFirst().let { detector.judge(it.second, it.third) }
            detector.nextWindow()?.let { pending += Triple(index + 5, it, fingerprint(recognizer, it.samples)) }
            reducer.measure(DoubleArray(480) { frame[it] / 32768.0 }, factors, true)
            val level = 10 * log10(frame.sumOf { it.toDouble() * it } / 480 / 32768.0 / 32768.0 + 1e-12)
            if (truth[index].toInt() == 0 || level < -60) return@forEachIndexed
            val kind = if (truth[index].toInt() == 1) 0 else if (index < 1800) 1 else 2
            counts.total[kind]++
            if (detector.talker == Talker.SELF) counts.dimmed[kind]++
            counts.held[kind] -= VoiceBooster.factorToDecibel(factors[479])
        }
        return counts
    }

    @Test fun measure() {
        assumeTrue(folder.isDirectory)
        val model = File("src/main/assets/stimmerkennung.onnx").readBytes()
        val report = StringBuilder()
        val shows = folder.listFiles()!!.filter { it.name.endsWith("info.txt") }.sorted().groupBy({ it.readText() }, { it.name.take(2) })
        for ((name, tuning) in tunings) for ((louder, numbers) in shows) {
            val all = numbers.parallelStream().map { number -> VoiceRecognizer(model).use { watch(it, number, tuning) } }.toList()
            fun mean(kind: Int) = all.map { it.share(kind) }.average().toInt()
            fun loss(kind: Int) = "%.1f".format(all.map { it.loss(kind) }.average())
            report.append("$name, eigene Stimme $louder dB lauter: eigene leiser ${mean(0)} % ${all.map { it.share(0) }.sorted()}, " +
                "Fernseher fälschlich leiser: erste 15 s ${mean(1)} % ${all.map { it.share(1) }.sorted()}, danach ${mean(2)} %; " +
                "Stille leiser nimmt dem Fernseher ${loss(1)} dB, danach ${loss(2)} dB\n")
        }
        File("../ausgabe/bericht_fernsehen.txt").writeText(report.toString())
    }

    private val tunings = mapOf("Standard" to OwnVoiceDetector.Tuning())
}
