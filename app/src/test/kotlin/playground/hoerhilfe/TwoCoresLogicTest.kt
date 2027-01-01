package playground.hoerhilfe

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Test

class TwoCoresLogicTest {
    @Test fun secondCoreFinishesEveryHandover() {
        var count = 0
        SecondCore { count++ }.use { core ->
            repeat(5000) { round ->
                core.begin()
                core.await()
                assertEquals(round + 1, count)
            }
        }
    }

    @Test fun problemOnSecondCoreReachesTheSoundThread() {
        SecondCore { error("kaputt") }.use { core ->
            core.begin()
            try {
                core.await()
            } catch (expected: IllegalStateException) {
                return
            }
        }
        fail("Der Fehler ging verloren")
    }

    /** S6 Edge: 120 ms je Erkennung. Alle 100 ms wären das mehr als eine Sekunde Arbeit je Sekunde. */
    @Test fun slowPhonesAskLessOften() {
        assertEquals("schnelle Handys wie bisher", 1600, OwnVoice.pace(false, 40f))
        assertEquals(1600, OwnVoice.pace(true, 20f))
        assertEquals(5760, OwnVoice.pace(true, 120f))
        assertEquals("höchstens halbe Sekunde", 8000, OwnVoice.pace(true, 900f))
    }

    @Test fun choosesTheFilterBeforeTheSoundStarts() {
        fun choose(quick: Float, light: Float) = Fitting.choose { if (it) quick else light }.run { effort to tooSlow }
        assertEquals("S10e", Effort.TWO_CORES to false, choose(5.6f, 3f))
        assertEquals("Der Rauschfilter wird leichter, das Netz bleibt", Effort.LIGHT_FILTER to false, choose(15f, 7.5f))
        assertEquals("hoffnungslos, und die App sagt es", Effort.LIGHT_FILTER to true, choose(30f, 14f))
    }

    @Test fun choosesTheFastCores() {
        val bigLittle = (0..7).associateWith { if (it < 4) 1500000 else 2100000 }
        assertArrayEquals(intArrayOf(4, 5, 6, 7), FastCores.choose(bigLittle))
        assertEquals(0, FastCores.choose((0..3).associateWith { 2000000 }).size)
        assertEquals("unlesbar", 0, FastCores.choose((0..7).associateWith { 0 }).size)
        assertEquals("einer allein genügt nicht", 0, FastCores.choose((0..7).associateWith { if (it == 7) 3000000 else 1800000 }).size)
    }
}
