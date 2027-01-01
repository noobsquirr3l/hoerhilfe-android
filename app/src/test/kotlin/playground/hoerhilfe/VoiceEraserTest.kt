package playground.hoerhilfe

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.sin
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceEraserTest {
    private val model = File("src/main/assets/stimme_entfernen.onnx").readBytes()
    private val scale = ByteBuffer.wrap(File("src/main/assets/stimmen_skala.bin").readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
        .let { FloatArray(it.remaining()).also(it::get) }

    @Test fun keepsAForeignSoundAndClosesCleanly() {
        val eraser = VoiceEraser(model, VoiceRecognizer.normalize(FloatArray(192) { sin(it * 1.7f) }), -40f, scale)
        val frame = ShortArray(VoiceEraser.FRAME)
        var loudest = 0
        repeat(300) { round ->
            for (index in frame.indices) frame[index] = (1000 * sin(0.03 * (round * frame.size + index))).toInt().toShort()
            assertTrue(eraser.process(frame))
            loudest = maxOf(loudest, frame.maxOf { abs(it.toInt()) })
        }
        eraser.close()
        assertFalse(eraser.process(frame))
        assertTrue("lautester Wert $loudest", loudest in 10..4000)
    }
}
