package playground.hoerhilfe

import org.junit.Assert.assertEquals
import org.junit.Test

class EraseTalkerTest {
    private val display = EraseTalker()
    private fun hear(frames: Int, removed: Float, lead: Float?, speaking: Boolean = true): Talker {
        repeat(frames) { display.judge(removed, lead, speaking) }
        return display.talker
    }

    @Test fun followsClearVoicesAtOnce() {
        assertEquals(Talker.NOBODY, hear(50, 0f, 0f, false))
        assertEquals(Talker.SELF, hear(10, 15f, 5f))
        assertEquals("Atemholen", Talker.SELF, hear(30, 0f, 0f, false))
        assertEquals(Talker.OTHER, hear(10, 0f, -5f))
        assertEquals(Talker.NOBODY, hear(60, 0f, 0f, false))
    }

    @Test fun staysCalmWhenUnsure() {
        hear(10, 15f, 5f)
        assertEquals(Talker.SELF, hear(20, 5f, -0.3f))
    }

    @Test fun aSimilarVoiceIsSomeoneElseEvenIfTheNetTakesSomeAway() {
        assertEquals(Talker.OTHER, hear(30, 12f, -5f))
    }

    @Test fun worksWithoutRecognition() {
        assertEquals(Talker.SELF, hear(10, 15f, null))
        assertEquals(Talker.OTHER, hear(10, 0f, null))
    }
}
