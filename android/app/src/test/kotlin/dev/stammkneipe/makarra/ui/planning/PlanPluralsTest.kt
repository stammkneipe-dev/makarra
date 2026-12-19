package dev.stammkneipe.makarra.ui.planning

import android.content.Context
import android.content.res.Configuration
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.R
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.util.Locale
import kotlin.test.assertEquals

/** The plan editor's set and rep counts follow each language's plural rules ("1 Satz", not "1 Sätze"). */
@RunWith(RobolectricTestRunner::class)
class PlanPluralsTest {
    private fun count(
        language: String,
        id: Int,
        n: Int,
    ): String {
        val base = ApplicationProvider.getApplicationContext<Context>()
        val config = Configuration(base.resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) }
        return base.createConfigurationContext(config).resources.getQuantityString(id, n, n)
    }

    @Test
    fun setsAndRepsAreSingularForOne() {
        val sets = R.plurals.planning_plan_set_count
        val reps = R.plurals.planning_plan_rep_count
        assertEquals("1 Satz", count("de", sets, 1))
        assertEquals("3 Sätze", count("de", sets, 3))
        assertEquals("1 Wiederholung", count("de", reps, 1))
        assertEquals("1 set", count("en", sets, 1))
        assertEquals("1 serie", count("es", sets, 1))
        assertEquals("1 série", count("pt", sets, 1))
        assertEquals("21 підхід", count("uk", sets, 21))
        assertEquals("3 підходи", count("uk", sets, 3))
        assertEquals("5 підходів", count("uk", sets, 5))
        // %d formats in the locale: Arabic shows Arabic-Indic digits.
        assertEquals("٢ مجموعتان", count("ar", sets, 2))
    }
}
