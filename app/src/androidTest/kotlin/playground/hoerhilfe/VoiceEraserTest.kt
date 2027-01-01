package playground.hoerhilfe

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Läuft das Netz auf dem Gerät, bleibt ein fremder Ton stehen und passt es in die 10 ms? */
@RunWith(AndroidJUnit4::class)
class VoiceEraserTest {
    @Test fun runsInTimeAndClosesCleanly() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val model = context.assets.open("stimme_entfernen.onnx").use { it.readBytes() }
        val fingerprint = VoiceRecognizer.normalize(FloatArray(192) { sin(it * 1.7f) })
        val scale = context.assets.open("stimmen_skala.bin").use { it.readBytes() }.let { bytes ->
            FloatArray(bytes.size / 4).also { ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().get(it) }
        }
        val eraser = VoiceEraser(model, fingerprint, -40f, scale)
        val frame = ShortArray(VoiceEraser.FRAME)
        var loudest = 0
        val times = LongArray(1000) { round ->
            for (index in frame.indices) frame[index] = (1000 * sin(0.03 * (round * frame.size + index))).toInt().toShort()
            val start = System.nanoTime()
            assertTrue(eraser.process(frame))
            loudest = maxOf(loudest, frame.maxOf { abs(it.toInt()) })
            System.nanoTime() - start
        }.sorted()
        Log.i("VoiceEraserTest", "Mitte ${times[500] / 1e6} ms, langsamste 1 % ${times[990] / 1e6} ms, lautester Wert $loudest")
        eraser.close()
        assertFalse(eraser.process(frame))
        assertTrue("lautester Wert $loudest", loudest in 10..4000)
        assertTrue("${times[500] / 1e6} ms", times[500] / 1e6 < 5)
    }
}
