package playground.hoerhilfe

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OwnVoiceDetectorTest {
    private val own = floatArrayOf(1f, 0f)
    private val other = floatArrayOf(0f, 1f)
    private var position = 0

    private fun frame(amplitude: Double, frequency: Int = 300) = ShortArray(480) {
        (amplitude * 32767 * sin(2 * PI * frequency * position++ / 48000)).toInt().toShort()
    }

    private fun OwnVoiceDetector.hear(milliseconds: Int, amplitude: Double, voice: FloatArray = own) =
        repeat(milliseconds / 10) {
            push(frame(amplitude))
            nextWindow()?.let { judge(it, voice) }
        }

    private fun detector() = OwnVoiceDetector(VoiceProfile(own, -40f)).also { it.hear(1000, 0.0) }

    @Test fun recognizesOwnAndOtherVoice() {
        val detector = detector()
        detector.hear(500, 0.05, own)
        assertEquals(Talker.SELF, detector.talker)
        detector.hear(200, 0.0)
        detector.hear(500, 0.05, other)
        assertEquals(Talker.OTHER, detector.talker)
        detector.hear(700, 0.0)
        assertEquals(Talker.NOBODY, detector.talker)
    }

    @Test fun guessesFromLoudnessBeforeTheNetworkAnswers() {
        val detector = detector()
        repeat(4) {
            detector.hear(1500, 0.01, own)
            detector.hear(300, 0.0)
            detector.hear(1500, 0.2, other)
            detector.hear(300, 0.0)
        }
        detector.hear(150, 0.01)
        assertEquals(Talker.SELF, detector.talker)
    }

    @Test fun judgementOfAnOldUtteranceIsIgnored() {
        val detector = detector()
        repeat(40) { detector.push(frame(0.05)) }
        val old = detector.nextWindow()!!
        repeat(20) { detector.push(frame(0.0)) }
        repeat(5) { detector.push(frame(0.05)) }
        detector.judge(old, own)
        assertEquals(Talker.UNSURE, detector.talker)
    }

    @Test fun shortAnswerAfterOwnSentenceStaysLoud() {
        val detector = detector()
        detector.hear(2000, 0.05, own)
        assertEquals(Talker.SELF, detector.talker)
        detector.hear(150, 0.0)
        repeat(25) {
            detector.push(frame(0.05, frequency = 150))
            assertTrue("${detector.talker}", detector.talker != Talker.SELF)
        }
    }

    @Test fun staysQuietAfterTakingABreath() {
        val detector = detector()
        detector.hear(2000, 0.05, own)
        detector.hear(150, 0.0)
        assertTrue(detector.carryingOn)
        detector.hear(40, 0.05, own)
        assertTrue(detector.carryingOn || detector.talker == Talker.SELF)
    }

    @Test fun opensAfterALongerPause() {
        val detector = detector()
        detector.hear(2000, 0.05, own)
        detector.hear(400, 0.0)
        detector.hear(40, 0.05, other)
        assertTrue(detector.justSpoke && !detector.carryingOn)
    }

    @Test fun afterOwnSentenceOnlyHalfLoudUntilItIsClear() {
        val detector = detector()
        detector.hear(2000, 0.05, own)
        detector.hear(150, 0.0)
        assertTrue(detector.justSpoke)
        repeat(60) {
            detector.push(frame(0.05, frequency = 150))
            detector.nextWindow()?.let { detector.judge(it, other) }
        }
        assertEquals(Talker.OTHER, detector.talker)
        detector.hear(150, 0.0, other)
        assertTrue(!detector.justSpoke)
    }

    @Test fun oneBadReadingDoesNotFlipTheVolume() {
        val detector = detector()
        detector.hear(2000, 0.05, own)
        repeat(12) { detector.push(frame(0.05)) }
        detector.judge(detector.nextWindow()!!, floatArrayOf(0.2f, 0.98f))
        assertEquals(Talker.SELF, detector.talker)
    }

    @Test fun pitchIsMeasured() {
        val tracker = PitchTracker()
        for (frequency in listOf(90.0, 140.0, 220.0, 330.0)) {
            var found = 0f
            for (part in 0 until 6) {
                found = tracker.track(FloatArray(160) { index ->
                    val time = (part * 160 + index) / 16000.0
                    (1..5).sumOf { sin(2 * PI * frequency * it * time) / it }.toFloat() * 0.1f
                })
            }
            assertEquals(frequency, Math.pow(2.0, found.toDouble()), frequency * 0.03)
        }
    }

    @Test fun silenceIsNeverChecked() = assertNull(detector().nextWindow())

    @Test fun dimmerIsSmoothAndReturnsToFull() {
        val dimmer = Dimmer(48000)
        val steady = { ShortArray(480) { 10000 } }
        var previous = 10000
        repeat(50) { steady().also { dimmer.process(it, -10f) }.forEach { assertTrue(abs(it - previous) < 20); previous = it.toInt() } }
        assertEquals(3162, previous, 5)
        repeat(200) { steady().also { dimmer.process(it, 0f) }.forEach { previous = it.toInt() } }
        assertEquals(10000, previous)
    }

    private fun assertEquals(expected: Int, actual: Int, tolerance: Int) = assertTrue("$actual", abs(expected - actual) <= tolerance)
}
