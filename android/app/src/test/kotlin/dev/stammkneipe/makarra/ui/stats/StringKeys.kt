package dev.stammkneipe.makarra.ui.stats

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import kotlin.test.assertEquals
import kotlin.test.assertTrue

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

/** Every [prefix] key exists in de (values) and every shipped language (PLAN.md section 8), with text. */
internal fun assertKeysShip(prefix: String) {
    val german = keys("values", prefix)
    assertTrue(german.isNotEmpty(), prefix)
    listOf("values-en", "values-es", "values-pt", "values-uk", "values-ar").forEach { folder ->
        val other = keys(folder, prefix)
        assertEquals(german.keys, other.keys, "$folder $prefix")
        assertTrue(other.values.all(String::isNotBlank), "$folder $prefix")
    }
}
