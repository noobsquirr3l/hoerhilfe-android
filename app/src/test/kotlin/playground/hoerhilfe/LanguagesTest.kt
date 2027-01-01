package playground.hoerhilfe

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class LanguagesTest {
    private val languages = File("src/main/res").listFiles { folder -> folder.name.startsWith("values") }!!
        .associate { it.name to read(File(it, "strings.xml")) }

    private fun read(file: File): Map<String, String> {
        val entries = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file).getElementsByTagName("string")
        return (0 until entries.length).map { entries.item(it) }
            .filter { it.attributes.getNamedItem("translatable") == null }
            .associate { it.attributes.getNamedItem("name").nodeValue to it.textContent }
    }

    @Test fun everyLanguageHasEveryTextWithTheSamePlaceholders() {
        assertEquals(7, languages.size)
        val english = languages.getValue("values")
        for ((language, texts) in languages) {
            assertEquals(language, english.keys, texts.keys)
            for ((name, text) in texts) {
                assertTrue("$language $name", text.isNotBlank())
                assertEquals("$language $name", placeholders(english.getValue(name)), placeholders(text))
            }
        }
    }

    private fun placeholders(text: String) = Regex("%(%|\\d\\$[.0-9]*[a-z])").findAll(text).map { it.value }.sorted().toList()

    /** Die Hilfe nennt Knöpfe und Regler genau so, wie sie beschriftet sind. */
    @Test fun helpUsesTheRealLabels() {
        val mentioned = mapOf(
            "help_table" to listOf("preset_conversation"),
            "help_place" to listOf("voice_louder"),
            "help_start" to listOf("power_on", "preset_conversation", "preset_television"),
            "help_learn" to listOf("learn"),
            "help_trouble" to listOf(
                "more_settings", "how_much_quieter", "dampen_surroundings", "voice_clearer", "sound_warmer",
                "silence_quieter", "direct_sound", "preset_television", "preset_conversation",
            ),
        )
        for ((language, texts) in languages) for ((help, labels) in mentioned) for (label in labels) {
            val words = texts.getValue(label).substringBefore(" (")
            assertTrue("$language: $words fehlt in $help", Regex("[„“«”]\\s?${Regex.escape(words)}\\s?[“”»]").containsMatchIn(texts.getValue(help)))
        }
    }
}
