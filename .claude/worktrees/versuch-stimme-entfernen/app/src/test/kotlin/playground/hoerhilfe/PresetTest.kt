package playground.hoerhilfe

import org.junit.Assert.assertEquals
import org.junit.Test

class PresetTest {
    @Test fun choiceFollowsTheSettings() {
        for (preset in Preset.entries) {
            preset.apply()
            assertEquals(preset, Preset.current())
        }
        Settings.gainDecibel += 1
        assertEquals(null, Preset.current())
    }
}
