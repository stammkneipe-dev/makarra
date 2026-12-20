package dev.stammkneipe.makarra.ui.ai

import androidx.compose.ui.text.font.FontWeight
import org.junit.Test
import kotlin.test.assertEquals

class CoachMarkdownTest {
    @Test
    fun boldAndBulletsRender() {
        val out = coachMarkdown("Plan **Push** heute\n- Bank\n* Dips")
        assertEquals("Plan Push heute\n•  Bank\n•  Dips", out.text)
        val bold = out.spanStyles.single()
        assertEquals(FontWeight.Bold, bold.item.fontWeight)
        assertEquals("Push", out.text.substring(bold.start, bold.end))
    }

    @Test
    fun anUnclosedMarkerStaysLiteralWhileStreaming() {
        assertEquals("Das **ist", coachMarkdown("Das **ist").text)
    }
}
