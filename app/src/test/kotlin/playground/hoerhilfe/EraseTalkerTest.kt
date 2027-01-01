package playground.hoerhilfe

import org.junit.Assert.assertEquals
import org.junit.Test

class EraseTalkerTest {
    private val display = EraseTalker()
    private fun hear(frames: Int, removed: Float, speechLeft: Boolean): Talker {
        repeat(frames) { display.judge(removed, speechLeft) }
        return display.talker
    }

    @Test fun tellsWhoSpeaks() {
        assertEquals(Talker.NOBODY, hear(50, 0f, false))
        assertEquals(Talker.SELF, hear(20, 15f, true))
        assertEquals("kurze Pause", Talker.SELF, hear(20, 0f, false))
        assertEquals(Talker.SELF, hear(20, 9f, false))
        assertEquals(Talker.OTHER, hear(50, 1f, true))
        assertEquals(Talker.NOBODY, hear(50, 0f, false))
    }
}
