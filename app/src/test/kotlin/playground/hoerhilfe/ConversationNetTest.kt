package playground.hoerhilfe

import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.abs
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test

/** Rechnet das Handy den Bordcomputer wie das Training? Vergleichswerte aus dem Trainingsordner, nur auf Wunsch: GOLD=<Ordner>. */
class ConversationNetTest {
    private fun floats(file: File) = ByteBuffer.wrap(file.readBytes()).order(ByteOrder.LITTLE_ENDIAN).asFloatBuffer().let { FloatArray(it.remaining()).also(it::get) }

    @Test fun matchesTraining() {
        val gold = File(System.getenv("GOLD") ?: "")
        assumeTrue(gold.resolve("ein.pcm").exists())
        val assets = File("src/main/assets")
        val sound = ByteBuffer.wrap(gold.resolve("ein.pcm").readBytes()).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().let { ShortArray(it.remaining()).also(it::get) }
        val wanted = floats(gold.resolve("bord.bin"))
        val recognizer = VoiceRecognizer(File("src/main/assets/stimmerkennung.onnx").readBytes())
        val eraser = VoiceEraser(File(System.getenv("NETZ") ?: "src/main/assets/stimme_entfernen.onnx").readBytes(), floats(gold.resolve("abdruck.bin")), VoiceEraser.TRAINED_LEVEL, floats(assets.resolve("stimmen_skala.bin")))
        val result = ByteBuffer.allocate(2 * sound.size).order(ByteOrder.LITTLE_ENDIAN)
        var worst = 0f
        val apartAt = sortedMapOf<Int, Float>()
        for (number in 0 until sound.size / VoiceEraser.FRAME) {
            val board = eraser.board.current()
            for (place in board.indices) {
                val apart = abs(board[place] - wanted[number * board.size + place])
                apartAt[place] = maxOf(apartAt[place] ?: 0f, apart)
                // Genau bei 8 kHz endet der Ton des Trainings, der des Handys geht weiter: Nur dieser Rand der Klangfarben darf abweichen.
                if (place in EDGES) assertTrue(apart < 0.3f) else worst = maxOf(worst, apart)
            }
            val frame = sound.copyOfRange(number * VoiceEraser.FRAME, (number + 1) * VoiceEraser.FRAME)
            eraser.process(frame)
            eraser.board.work(recognizer)
            frame.forEach(result::putShort)
        }
        gold.resolve("aus.pcm").writeBytes(result.array())
        println("Stellen über 0,02: " + apartAt.filter { it.value > 0.02f }.map { "${it.key}: %.3f".format(it.value) })
        println("größte Abweichung des Bordcomputers: $worst")
        assertTrue("Abweichung $worst", worst < 0.05f)
    }

    private companion object {
        val EDGES = setOf(362, 524)
    }
}
