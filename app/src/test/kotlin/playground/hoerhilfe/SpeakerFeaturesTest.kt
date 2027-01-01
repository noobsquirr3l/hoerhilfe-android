package playground.hoerhilfe

import org.junit.Assert.assertEquals
import org.junit.Test

class SpeakerFeaturesTest {
    /** Erwartete Werte stammen aus kaldi_native_fbank (povey-Fenster, 80 Bereiche, ohne Dither). */
    @Test fun matchesKaldi() {
        var seed = 1L
        val noise = FloatArray(6400) {
            seed = (seed * 1103515245 + 12345) % (1L shl 31)
            (seed.toDouble() / (1L shl 31) - 0.5).toFloat()
        }
        val features = SpeakerFeatures().compute(noise)
        assertEquals(38 * SpeakerFeatures.BANDS, features.size)
        val expected = mapOf(
            0 to floatArrayOf(1.1023f, -1.1564f, -1.1128f, 0.1759f),
            20 to floatArrayOf(0.5042f, 1.3149f, -0.876f, 0.5587f),
            37 to floatArrayOf(-0.6823f, -0.0652f, -0.6572f, 0.4454f),
        )
        for ((frame, values) in expected) {
            intArrayOf(0, 10, 40, 79).forEachIndexed { index, band ->
                assertEquals("Zeile $frame Bereich $band", values[index], features[frame * SpeakerFeatures.BANDS + band], 0.002f)
            }
        }
    }
}
