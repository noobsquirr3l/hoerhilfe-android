package playground.hoerhilfe

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class ShownDecibelTest {
    private val shown = ShownDecibel()
    private fun speak(removed: Float, frames: Int) = repeat(frames) { shown.follow(1e-3f, 1e-3f * 10f.pow(-removed / 10)) }

    @Test fun jumpsWithinAFewTenths() {
        speak(0f, 100)
        speak(20f, 20)
        println("nach 0,2 s: ${shown.decibel}")
        assertTrue(shown.decibel > 12f)
        speak(20f, 20)
        println("nach 0,4 s: ${shown.decibel}")
        assertEquals(20f, shown.decibel, 2f)
        speak(0f, 20)
        println("anderer spricht, nach 0,2 s: ${shown.decibel}")
        assertTrue(shown.decibel < 4f)
    }

    @Test fun staysInSilence() {
        speak(20f, 200)
        val last = shown.decibel
        repeat(500) { shown.follow(1e-7f, 1e-7f) }
        assertEquals(last, shown.decibel, 0.5f)
    }
}
