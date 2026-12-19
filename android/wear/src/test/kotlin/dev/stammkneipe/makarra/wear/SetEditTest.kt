package dev.stammkneipe.makarra.wear

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.Locale

/** The rotary edit of the open set (iOS `SetView` Digital Crown fields). */
class SetEditTest {
    @Test
    fun repsStepByOneInsideOneToHundred() {
        val edit = SetEdit.of(8, 50.0)
        assertEquals(9, edit.stepped(SetField.Reps, 1).reps)
        assertEquals(1, edit.stepped(SetField.Reps, -20).reps)
        assertEquals(100, edit.stepped(SetField.Reps, 500).reps)
        assertEquals(50.0, edit.stepped(SetField.Reps, 1).weightKg)
    }

    @Test
    fun weightStepsByOneKgInsideZeroToFiveHundredAndKeepsHundredths() {
        val edit = SetEdit.of(8, 61.25)
        assertEquals(62.25, edit.stepped(SetField.Weight, 1).weightKg)
        assertEquals(0.0, edit.stepped(SetField.Weight, -100).weightKg)
        assertEquals(500.0, SetEdit.of(8, 499.0).stepped(SetField.Weight, 5).weightKg)
        assertEquals(8, edit.stepped(SetField.Weight, 1).reps)
    }

    @Test
    fun bodyweightStartsFromZeroOnceTurned() {
        assertEquals(1.0, SetEdit.of(8, null).stepped(SetField.Weight, 1).weightKg)
        assertEquals(null, SetEdit.of(8, null).stepped(SetField.Reps, 1).weightKg)
    }

    @Test
    fun phoneValuesOutsideTheBoundsAreRepaired() {
        assertEquals(SetEdit(1, 500.0), SetEdit.of(0, 900.0))
    }

    @Test
    fun rotaryPixelsAddUpToWholeStepsAndAReversalDropsTheRest() {
        val steps = RotarySteps(30f)
        assertEquals(0, steps.steps(20f))
        assertEquals(1, steps.steps(20f))
        assertEquals(2, steps.steps(60f))
        assertEquals(0, steps.steps(-20f))
        assertEquals(-1, steps.steps(-20f))
        steps.reset()
        assertEquals(0, steps.steps(29f))
    }

    @Test
    fun weightNumberKeepsTwoDigitsInTheLocale() {
        assertEquals("61,25", weightNumber(61.25, Locale.GERMAN))
        assertEquals("61.25", weightNumber(61.25, Locale.ENGLISH))
        assertEquals("80", weightNumber(80.0, Locale.ENGLISH))
        assertEquals("1200", weightNumber(1200.0, Locale.ENGLISH))
    }
}
