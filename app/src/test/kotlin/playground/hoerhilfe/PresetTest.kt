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

    @Test fun oldConversationGetsTheNewValues() {
        Preset.CONVERSATION.apply()
        Settings.suppressionDecibel = 60f
        Settings.warmthDecibel = 6f
        Preset.renewConversation()
        assertEquals(Preset.CONVERSATION, Preset.current())
    }

    @Test fun ownSettingsStayAsTheyAre() {
        Preset.CONVERSATION.apply()
        Settings.suppressionDecibel = 60f
        Settings.warmthDecibel = 6f
        Settings.gainDecibel = 20f
        Preset.renewConversation()
        assertEquals(60f, Settings.suppressionDecibel)
        assertEquals(6f, Settings.warmthDecibel)
    }
}
