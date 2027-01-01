package playground.hoerhilfe

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Lernen und Erkennen in Echtzeit, hinter dem Rauschfilter. Braucht Gespräche in /data/local/tmp (siehe README). */
@RunWith(AndroidJUnit4::class)
class OwnVoiceTest {
    private val folder = File("/data/local/tmp/gespraeche")

    private fun frames(name: String): List<ShortArray> {
        val bytes = File(folder, name).readBytes()
        val samples = ShortArray(bytes.size / 2)
        ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(samples)
        return (0..samples.size - 480 step 480).map { samples.copyOfRange(it, it + 480) }
    }

    /** Gibt die Häppchen im echten Takt weiter, wie es das Mikrofon tut. */
    private fun play(frames: List<ShortArray>, filter: NoiseFilter, ownVoice: OwnVoice, heard: (Int, Float) -> Unit) {
        val start = System.nanoTime()
        frames.forEachIndexed { index, frame ->
            val wait = start + index * 10_000_000L - System.nanoTime()
            if (wait > 0) Thread.sleep(wait / 1_000_000, (wait % 1_000_000).toInt())
            filter.process(frame, true)
            heard(index, ownVoice.listen(filter.voiceOnly, filter.voiceOnly, false))
        }
    }

    @Test fun learnsAndRecognizes() {
        assumeTrue(File(folder, "10_wahrheit.raw").canRead())
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        context.getSharedPreferences("stimmprofil", 0).edit().clear().commit()
        Settings.dimOwnVoice = true
        for (number in listOf("00", "10", "12")) {
            val filter = NoiseFilter(context).apply { setSuppression(20f) }
            val ownVoice = OwnVoice(context, filter.delayMilliseconds)
            Settings.learningRequested = true
            while (ownVoice.learningPercent == null && ownVoice.failure == null) Thread.sleep(10)
            play(frames("${number}_lernen.raw"), filter, ownVoice) { _, _ -> }
            Thread.sleep(300)
            assertNull(ownVoice.failure)
            assertTrue(Settings.learningResult, Settings.learningResult!!.startsWith(context.getString(R.string.voice_learned).substringBefore("%")))
            val truth = File(folder, "${number}_wahrheit.raw").readBytes()
            val hits = IntArray(4)
            val times = IntArray(4)
            val lag = filter.delayMilliseconds / 10
            play(frames("${number}_gespraech.raw"), filter, ownVoice) { index, dimming ->
                val kind = truth.getOrElse(index - lag) { 0 }.toInt()
                times[kind]++
                if (dimming <= -10f) hits[kind]++
            }
            Log.i("OwnVoiceTest", "$number: eigene leiser ${100 * hits[1] / times[1]} %, andere fälschlich " +
                "${100 * hits[2] / times[2]} %, kurze Antworten ${100 * hits[3] / times[3]} %, Netz ${ownVoice.computeMilliseconds} ms")
            ownVoice.stop()
            filter.release()
            assertTrue(hits[1] * times[2] > 3 * hits[2] * times[1])
        }
    }
}
