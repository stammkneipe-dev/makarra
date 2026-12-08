package dev.stammkneipe.makarra.model

import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.test.fail

/** PLAN.md section 12: `:core:model` stays free of Android and OkHttp. */
class ModelStaysPureTest {
    @Test
    fun modelDoesNotImportAndroidOrHttp() {
        // Gradle runs unit tests with the module directory as the working directory.
        val main = File("src/main")
        assertTrue(main.isDirectory, "expected sources at ${main.absolutePath}")

        val offenders =
            main
                .walkTopDown()
                .filter { it.isFile && it.extension == "kt" }
                .flatMap { file ->
                    file.readLines().mapIndexedNotNull { index, line ->
                        val hit = isCode(line) && FORBIDDEN.containsMatchIn(line)
                        if (hit) "${file.path}:${index + 1}: ${line.trim()}" else null
                    }
                }.toList()

        if (offenders.isNotEmpty()) fail("Android or OkHttp in :core:model:\n" + offenders.joinToString("\n"))
    }

    private fun isCode(line: String): Boolean {
        val trimmed = line.trimStart()
        return !trimmed.startsWith("//") && !trimmed.startsWith("*") && !trimmed.startsWith("/*")
    }

    private companion object {
        // A package prefix at a word boundary, so `myandroid.x` does not match but `android.os.Bundle` does.
        val FORBIDDEN = Regex("""\b(android|androidx|okhttp3)\.""")
    }
}
