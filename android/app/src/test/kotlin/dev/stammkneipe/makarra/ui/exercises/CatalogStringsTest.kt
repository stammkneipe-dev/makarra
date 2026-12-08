package dev.stammkneipe.makarra.ui.exercises

import org.junit.Test
import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** #154 acceptance: every `catalog_` key exists in de (values), en, and es, with text. */
class CatalogStringsTest {
    private fun keys(folder: String): Map<String, String> {
        val file = File("src/main/res/$folder/strings.xml")
        val strings =
            DocumentBuilderFactory
                .newInstance()
                .newDocumentBuilder()
                .parse(file)
                .getElementsByTagName("string")
        return (0 until strings.length)
            .map { strings.item(it) }
            .map { it.attributes.getNamedItem("name").nodeValue to it.textContent }
            .filter { (name, _) -> name.startsWith("catalog_") }
            .toMap()
    }

    @Test
    fun everyCatalogKeyShipsInAllThreeLanguages() {
        val german = keys("values")
        assertTrue(german.isNotEmpty())
        listOf("values-en", "values-es").forEach { folder ->
            val other = keys(folder)
            assertEquals(german.keys, other.keys, folder)
            assertTrue(other.values.all(String::isNotBlank), folder)
        }
    }
}
