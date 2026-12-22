package dev.stammkneipe.makarra.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The live set bar's keyboard input: the API bounds, both separators, exact decimals. */
class SetEntryInputTest {
    @Test
    fun repsAreWholeAndInsideTheApiBounds() {
        assertEquals(8, SetEntryInput.reps("8"))
        assertEquals(100, SetEntryInput.reps("100"))
        assertNull(SetEntryInput.reps(""))
        assertNull(SetEntryInput.reps("0"))
        assertNull(SetEntryInput.reps("101"))
        assertNull(SetEntryInput.reps("6,5"))
    }

    @Test
    fun theRepsFieldKeepsDigitsOnly() {
        assertEquals("12", SetEntryInput.repsText("1a2"))
        assertEquals("123", SetEntryInput.repsText("1234"))
    }

    @Test
    fun aCommaAndADotBothReadAsTheDecimalSeparator() {
        assertEquals(62.5, SetEntryInput.weightKg("62,5"))
        assertEquals(62.5, SetEntryInput.weightKg("62.5"))
        assertEquals(1.25, SetEntryInput.weightKg("1,25"))
        assertEquals(0.0, SetEntryInput.weightKg("0"))
        assertEquals(500.0, SetEntryInput.weightKg("500"))
    }

    @Test
    fun anUnreadableOrOutOfRangeWeightIsNull() {
        assertNull(SetEntryInput.weightKg(""))
        assertNull(SetEntryInput.weightKg(","))
        assertNull(SetEntryInput.weightKg("1,2.3"))
        assertNull(SetEntryInput.weightKg("500,01"))
        assertNull(SetEntryInput.weightKg("abc"))
    }

    @Test
    fun arabicDigitsAndTheArabicSeparatorReadTheSame() {
        assertEquals(62, SetEntryInput.reps("\u0666\u0662"))
        assertEquals(62.5, SetEntryInput.weightKg("\u0666\u0662\u066B\u0665"))
    }

    @Test
    fun theWeightFieldKeepsOneSeparatorAndDigits() {
        assertEquals("62,5", SetEntryInput.weightText("62,5"))
        assertEquals("62.5", SetEntryInput.weightText("62.5 kg"))
        assertEquals("1,23", SetEntryInput.weightText("1,2.3"))
        assertEquals("500.00", SetEntryInput.weightText("500.001"))
    }

    @Test
    fun theWeightFieldIsShapedLikeFourWholeDigitsAndTwoDecimals() {
        assertEquals("1234", SetEntryInput.weightText("123456"))
        assertEquals("1234,56", SetEntryInput.weightText("1234,567"))
        assertEquals("0,12", SetEntryInput.weightText("0,123"))
        assertEquals("12,3", SetEntryInput.weightText("12,3"))
        assertEquals("1234,", SetEntryInput.weightText("1234,"))
    }

    @Test
    fun typedDecimalsRoundTripThroughTheDraftText() {
        val half = SetEntryInput.weightKg("62,5")
        val quarter = SetEntryInput.weightKg("1,25")
        assertEquals("62.5", half?.let { WeightText.display(it, java.util.Locale.US) })
        assertEquals("62.5", half?.let(WeightText::exact))
        assertEquals("1.25", quarter?.let { WeightText.display(it, java.util.Locale.US) })
        assertEquals("1.25", quarter?.let(WeightText::exact))
        assertEquals(62.5, half?.let { WeightText.display(it, java.util.Locale.US) }?.toDouble())
        assertEquals(1.25, quarter?.let(WeightText::exact)?.toDouble())
    }
}
