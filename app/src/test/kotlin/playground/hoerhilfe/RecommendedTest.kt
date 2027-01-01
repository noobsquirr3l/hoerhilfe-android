package playground.hoerhilfe

import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

class RecommendedTest {
    private fun sliders() = listOf(Settings.gainDecibel, Settings.eraseDecibel, Settings.dimDecibel, Settings.suppressionDecibel,
        Settings.clarityDecibel, Settings.warmthDecibel, Settings.softerSDecibel)
    private fun switches() = listOf(Settings.eraseOwnVoice, Settings.dimOwnVoice, Settings.filterEnabled, Settings.quietSpeech,
        Settings.silenceReduced, Settings.multibandEnabled)

    @Before fun recommended() = Recommended.apply()

    @Test fun bringsBackTheSoundThatWorkedOnThePhone() {
        Settings.gainDecibel = 25f; Settings.eraseDecibel = 0f; Settings.dimDecibel = 1f; Settings.suppressionDecibel = 60f
        Settings.clarityDecibel = 0f; Settings.warmthDecibel = 0f; Settings.softerSDecibel = 0f
        Settings.eraseOwnVoice = false; Settings.dimOwnVoice = true; Settings.filterEnabled = false; Settings.quietSpeech = false
        Settings.silenceReduced = false; Settings.multibandEnabled = false
        Recommended.apply()
        assertEquals(listOf(12f, 30f, 10f, 30f, 8f, 6f, 6f), sliders())
        assertEquals(listOf(true, false, true, true, true, true), switches())
    }

    private fun stored(dim: Float, surroundings: Float, gain: Float, clarity: Float, warmth: Float, erase: Boolean) {
        Settings.dimDecibel = dim; Settings.eraseDecibel = dim; Settings.suppressionDecibel = surroundings; Settings.gainDecibel = gain
        Settings.clarityDecibel = clarity; Settings.warmthDecibel = warmth; Settings.eraseOwnVoice = erase; Settings.multibandEnabled = false
        Settings.dimOwnVoice = true
    }

    @Test fun oldPresetsGetTheNewSoundButStayAsLoud() {
        for ((old, gain) in listOf<Pair<() -> Unit, Float>>(
            { stored(30f, 60f, 24f, 8f, 6f, true) } to 24f,
            { stored(30f, 40f, 24f, 8f, 12f, true) } to 24f,
            { stored(15f, 20f, 18f, 12f, 6f, false) } to 18f, // „Gruppe und Fernsehen“
        )) {
            old()
            Recommended.renewOldPresets()
            assertEquals(listOf(gain, 30f, 10f, 30f, 8f, 6f, 6f), sliders())
            assertEquals(listOf(true, false, true, true, true, true), switches())
        }
    }

    @Test fun whoTurnedRemovingOffKeepsItOff() {
        stored(30f, 40f, 24f, 8f, 12f, false)
        Recommended.renewOldPresets()
        assertEquals(false, Settings.eraseOwnVoice)
        assertEquals(10f, Settings.dimDecibel)
    }

    @Test fun ownSettingsStayAsTheyAre() {
        stored(30f, 40f, 20f, 8f, 12f, true)
        Recommended.renewOldPresets()
        assertEquals(listOf(20f, 30f, 30f, 40f, 8f, 12f, 6f), sliders())
        assertEquals(false, Settings.multibandEnabled)
    }

    @Test fun unchangedSettingsLeaveItToTheNet() {
        Settings.dimOwnVoice = true
        Recommended.leaveItToTheNet()
        assertEquals(false, Settings.dimOwnVoice)
    }

    @Test fun whoChangedItKeepsBoth() {
        Settings.dimOwnVoice = true; Settings.dimDecibel = 20f
        Recommended.leaveItToTheNet()
        assertEquals(true, Settings.dimOwnVoice)
        Settings.dimDecibel = 10f; Settings.eraseOwnVoice = false
        Recommended.leaveItToTheNet()
        assertEquals("sonst wäre gar nichts mehr an", true, Settings.dimOwnVoice)
    }
}
