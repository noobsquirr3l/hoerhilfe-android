package playground.hoerhilfe

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.log10
import kotlin.math.max
import org.junit.Assume.assumeTrue
import org.junit.Test

/**
 * Misst an künstlich zusammengesetzten Gesprächen, wie schnell und sicher die eigene Stimme erkannt wird.
 * Läuft nur, wenn ausgabe/gespraeche vorhanden ist (siehe README).
 */
class ConversationTest {
    private val folder = File("../ausgabe/gespraeche")

    private fun read(name: String): List<ShortArray> {
        val bytes = File(folder, name).readBytes()
        val samples = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        return (0..samples.size - 480 step 480).map { samples.copyOfRange(it, it + 480) }
    }

    private fun learn(recognizer: VoiceRecognizer, frames: List<ShortArray>, tuning: OwnVoiceDetector.Tuning): VoiceProfile {
        val detector = OwnVoiceDetector(null, tuning)
        val learner = VoiceLearner()
        for (frame in frames) {
            detector.push(frame)
            detector.nextWindow()?.let { learner.add(fingerprint(recognizer, it.samples), detector.currentLevel(), detector.currentPitch()) }
        }
        return learner.finish()
    }

    /** Gleiche Stücke rechnet das Netz nur einmal, das spart beim Vergleichen von Einstellungen viel Zeit. */
    private val known = ConcurrentHashMap<List<Int>, FloatArray>()

    private fun fingerprint(recognizer: VoiceRecognizer, samples: FloatArray) =
        known.getOrPut(listOf(samples.size, samples.contentHashCode(), samples.copyOf(samples.size / 2).contentHashCode())) {
            recognizer.fingerprint(samples)
        }

    private class Result {
        val perVoice = mutableListOf<Int>()
        val typical = mutableListOf<Float>()
        var start = 0
        var middle = 0

        private val dimmedTime = IntArray(4)
        private val time = IntArray(4)
        private var swallowed = 0
        private var replies = 0

        fun addTurn(kind: Int, dimmed: List<Boolean>) {
            val hits = dimmed.count { it }
            dimmedTime[kind] += hits
            time[kind] += dimmed.size
            if (kind == SHORT_REPLY) {
                replies++
                if (hits * 2 > dimmed.size) swallowed++
            }
        }

        fun add(more: Result) {
            for (kind in time.indices) {
                dimmedTime[kind] += more.dimmedTime[kind]
                time[kind] += more.time[kind]
            }
            swallowed += more.swallowed
            start += more.start
            middle += more.middle
            perVoice += more.share(OWN)
            typical += more.typical
            replies += more.replies
        }

        private fun share(kind: Int) = 100 * dimmedTime[kind] / max(time[kind], 1)

        override fun toString() = "eigene Stimme leiser ${share(OWN)} % der Zeit, andere fälschlich ${share(OTHER)} %, " +
            "kurze Antworten ${share(SHORT_REPLY)} %, davon verschluckt $swallowed von $replies, laut: am Anfang ${100 * start / time[OWN]} %, mittendrin ${100 * middle / time[OWN]} %, je Stimme ${perVoice.sorted()}, Wiedererkennung ${typical.sorted().map { "%.2f".format(it) }}"
    }

    private fun converse(recognizer: VoiceRecognizer, number: String, tuning: OwnVoiceDetector.Tuning): Result {
        val result = Result()
        val profile = learn(recognizer, read("${number}_lernen.raw").take(1000), tuning)
        val detector = OwnVoiceDetector(profile, tuning)
        result.typical += profile.typicalSimilarity
        val truth = File(folder, "${number}_wahrheit.raw").readBytes()
        val dimmed = BooleanArray(truth.size)
        val audible = BooleanArray(truth.size)
        val dimmer = Dimmer(48000)
        var spokenSince = 0
        val reasons = IntArray(2)
        // Das Netz braucht auf dem Handy Zeit: Urteile kommen 50 ms später an.
        val pending = ArrayDeque<Triple<Int, OwnVoiceDetector.Window, FloatArray>>()
        read("${number}_gespraech.raw").take(truth.size).forEachIndexed { index, frame ->
            detector.push(frame)
            while (pending.isNotEmpty() && pending.first().first <= index) {
                pending.removeFirst().let { detector.judge(it.second, it.third) }
            }
            detector.nextWindow()?.let { pending += Triple(index + 5, it, fingerprint(recognizer, it.samples)) }
            // Was am Ohr ankommt: mehr als 5 dB leiser zählt als abgesenkt.
            val probe = ShortArray(480) { 10000 }
            dimmer.process(probe, if (detector.talker == Talker.SELF) -10f else 0f)
            dimmed[index] = probe[240] < 5600
            // Zwischen den Wörtern ist nichts zu hören, das zählt nicht.
            audible[index] = 10 * log10(frame.sumOf { it.toDouble() * it } / 480 / 32768.0 / 32768.0 + 1e-12) > -52
            spokenSince = if (audible[index]) spokenSince + 1 else if (index > 10 && (1..10).none { audible[index - it] }) 0 else spokenSince
            if (truth[index].toInt() == OWN && audible[index] && !dimmed[index]) reasons[if (spokenSince < 40) 0 else 1]++
        }
        var index = 0
        while (index < truth.size) {
            var end = index
            while (end < truth.size && truth[end] == truth[index]) end++
            result.addTurn(truth[index].toInt(), (index until end).filter { audible[it] }.map { dimmed[it] })
            index = end
        }
        result.start += reasons[0]
        result.middle += reasons[1]
        return result
    }

    @Test fun measure() {
        assumeTrue(folder.isDirectory)
        val model = File("src/main/assets/stimmerkennung.onnx").readBytes()
        val conversations = folder.listFiles()!!.filter { it.name.endsWith("info.txt") }.sorted()
            .groupBy({ it.readText() }, { it.name.take(2) })
        val report = StringBuilder()
        for ((name, tuning) in tunings) {
            for ((difference, numbers) in conversations) {
                val total = Result()
                numbers.parallelStream().map { number -> VoiceRecognizer(model).use { converse(it, number, tuning) } }
                    .toList().forEach(total::add)
                report.append("$name, Unterschied $difference dB: $total\n")
            }
        }
        File("../ausgabe/bericht.txt").writeText(report.toString())
    }

    /** Zum Vergleichen hier weitere Einstellungen eintragen. */
    private val tunings = mapOf(
        "Standard" to OwnVoiceDetector.Tuning(),
    )

    private companion object {
        const val OWN = 1
        const val OTHER = 2
        const val SHORT_REPLY = 3
    }
}
