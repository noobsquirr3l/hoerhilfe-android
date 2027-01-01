package playground.hoerhilfe

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Der Verstärker muss neben dem Netz in die 10 ms je Häppchen passen. */
@RunWith(AndroidJUnit4::class)
class BoosterSpeedTest {
    @Test fun leavesTimeForTheNetwork() {
        val booster = VoiceBooster(48000).apply { multibandEnabled = true }
        val frame = ShortArray(480)
        val rounds = (1..4).map {
            val start = System.nanoTime()
            repeat(300) {
                for (index in frame.indices) frame[index] = ((index * 7919) % 4000 - 2000).toShort()
                booster.process(frame)
            }
            (System.nanoTime() - start) / 1e6 / 300
        }
        Log.i("BoosterSpeedTest", "ms je Häppchen, vier Runden: $rounds")
        assertTrue("$rounds ms", rounds.last() < 3.0) // Debug braucht etwa dreimal so lange wie Release
    }
}
