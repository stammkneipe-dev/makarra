package dev.stammkneipe.makarra.model

import java.util.Locale
import kotlin.test.Test
import kotlin.test.assertEquals

/** The shared weight and clock text (#332): the phone and the watch cannot round apart. */
class FormattingTest {
    @Test
    fun weightDisplayKeepsWholeNumbersAndOneDecimal() {
        assertEquals("80", WeightText.display(80.0, Locale.US))
        assertEquals("82.5", WeightText.display(82.5, Locale.US))
        assertEquals("1.25", WeightText.display(1.25, Locale.US))
        assertEquals("0.5", WeightText.display(0.5, Locale.US))
        assertEquals("21.25", WeightText.display(21.25, Locale.US))
        assertEquals("2.5", WeightText.display(2.50001, Locale.US))
    }

    @Test
    fun weightDisplayFollowsTheLocaleDecimalSeparator() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.GERMANY)
            assertEquals("80", WeightText.display(80.0))
            assertEquals("82,5", WeightText.display(82.5))
            assertEquals("1,25", WeightText.display(1.25))
            assertEquals("72,6", WeightText.display(72.6))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun weightExactKeepsTheStoredValueForTheField() {
        assertEquals("80", WeightText.exact(80.0))
        assertEquals("82.25", WeightText.exact(82.25))
    }

    @Test
    fun clockFoldsHoursIntoMinutesAndClampsNegatives() {
        assertEquals("1:30", ClockText.mmss(90))
        assertEquals("61:01", ClockText.mmss(3_661))
        assertEquals("0:00", ClockText.mmss(-5))
    }
}
