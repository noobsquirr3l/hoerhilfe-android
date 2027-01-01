package playground.hoerhilfe

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RetryPauseTest {
    private var minutes = 0.0
    private val pause = RetryPause { (minutes * 60e9).toLong() }

    @Test fun triesAgainAfterEverLongerPauses() {
        assertTrue(pause.over())
        for (length in listOf(1, 2, 4, 8, 16, 16)) {
            pause.begin()
            minutes += length - 0.1
            assertFalse("nach fast $length Minuten", pause.over())
            minutes += 0.2
            assertTrue("nach $length Minuten", pause.over())
            assertFalse(pause.active)
        }
    }

    @Test fun switchingOffAndOnTriesAtOnce() {
        pause.begin()
        pause.begin()
        pause.forget()
        assertTrue(pause.over())
        pause.begin()
        minutes += 1.1
        assertTrue(pause.over())
    }
}
