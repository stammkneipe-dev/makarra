package dev.stammkneipe.makarra.model

import kotlin.test.Test
import kotlin.test.assertEquals

/** The shared weight and clock text (#332): the phone and the watch cannot round apart. */
class FormattingTest {
    @Test
    fun weightDisplayKeepsWholeNumbersAndOneDecimal() {
        assertEquals("80", WeightText.display(80.0))
        assertEquals("82.5", WeightText.display(82.5))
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
