package dev.stammkneipe.makarra.ui.planning

import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #160 and #161: every `planning_` and `programs_` key exists in de (values), en, and es, with text. */
class PlanningStringsTest {
    private fun keys(
        folder: String,
        prefix: String,
    ): Map<String, String> {
        val strings =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(File("src/main/res/$folder/strings.xml"))
                .getElementsByTagName("string")
        return (0 until strings.length)
            .map { strings.item(it) }
            .map { it.attributes.getNamedItem("name").nodeValue to it.textContent }
            .filter { (name, _) -> name.startsWith(prefix) }
            .toMap()
    }

    @Test
    fun everyPlanKeyShipsInAllSixLanguages() {
        val german = keys("values", "plan_")
        assertTrue(german.isNotEmpty())
        listOf("values-en", "values-es", "values-pt", "values-uk", "values-ar").forEach { folder ->
            val other = keys(folder, "plan_")
            assertEquals(german.keys, other.keys, folder)
            assertTrue(other.values.all(String::isNotBlank), folder)
        }
    }

    @Test
    fun everyPlanningAndProgramKeyShipsInAllThreeLanguages() {
        listOf("planning_", "programs_").forEach { prefix ->
            val german = keys("values", prefix)
            assertTrue(german.isNotEmpty(), prefix)
            listOf("values-en", "values-es").forEach { folder ->
                val other = keys(folder, prefix)
                assertEquals(german.keys, other.keys, "$folder $prefix")
                assertTrue(other.values.all(String::isNotBlank), "$folder $prefix")
            }
        }
    }
}
