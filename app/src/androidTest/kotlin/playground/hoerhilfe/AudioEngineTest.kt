package playground.hoerhilfe

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

/** Lässt den echten Tonweg laufen, mit und ohne Netz. */
@RunWith(AndroidJUnit4::class)
class AudioEngineTest {
    @Test fun runsWithAndWithoutFilter() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        instrumentation.uiAutomation.grantRuntimePermission(context.packageName, android.Manifest.permission.RECORD_AUDIO)
        var failure: String? = null
        val engine = AudioEngine(context, null) { failure = it }
        engine.start()
        try {
            // Der letzte Durchgang prüft auch das Zurückschalten im laufenden Betrieb.
            for ((directSound, filterEnabled) in listOf(false to true, true to true, true to false, false to false)) {
                Settings.directSound = directSound
                Settings.filterEnabled = filterEnabled
                Settings.multibandEnabled = true
                Thread.sleep(500)
                // Direkt nach dem Start des Emulators dauert das Laden der Netze lange.
                repeat(60) { if (engine.measurement == null && failure == null) Thread.sleep(500) }
                Thread.sleep(15000)
                Log.i("AudioEngineTest", "Oboe=$directSound Filter=$filterEnabled ${engine.measurement}")
                assertNull(failure)
                assertNotNull(engine.measurement)
                assertEquals(directSound, engine.measurement!!.path.startsWith("Oboe ("))
            }
        } finally {
            engine.stop()
            Settings.directSound = false
        }
    }
}
