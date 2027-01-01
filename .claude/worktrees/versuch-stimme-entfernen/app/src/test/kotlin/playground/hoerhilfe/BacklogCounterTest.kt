package playground.hoerhilfe

import org.junit.Assert.assertEquals
import org.junit.Test

class BacklogCounterTest {
    private val counter = BacklogCounter(480)

    @Test fun shortPeaksAreKept() {
        repeat(100) { counter.observe(if (it == 50) 100 else 3000) }
        assertEquals(0, counter.framesToSkip())
    }

    /** Ein Handy, das drei Häppchen Vorrat braucht: Fehlt Vorrat, setzt der Ton aus und der Vorrat wächst dadurch. */
    @Test fun skippingAndDropoutsDoNotAlternateForever() {
        var waiting = 3 * 480
        var skippedLate = 0
        repeat(60) { second ->
            repeat(100) { counter.observe(waiting) }
            val skipped = counter.framesToSkip()
            waiting -= skipped * 480
            if (second > 20) skippedLate += skipped
            while (waiting < 3 * 480) {
                waiting += 480
                counter.underrunHappened()
            }
        }
        assertEquals(0, skippedLate)
    }

    @Test fun lastingBacklogIsSkippedOnce() {
        repeat(100) { counter.observe(2000) }
        assertEquals(3, counter.framesToSkip())
        assertEquals("ohne neue Messung", 0, counter.framesToSkip())
        repeat(100) { counter.observe(2000 - 3 * 480) }
        assertEquals(0, counter.framesToSkip())
    }
}
